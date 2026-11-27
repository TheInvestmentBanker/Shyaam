import crypto from 'node:crypto';
import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { env } from '../config/env.js';
import { createPool, isNeonPooledUrl, shouldUseSsl, withTransaction } from './pool.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
export const defaultMigrationsDir = path.resolve(__dirname, '../../migrations');

const MIGRATION_LOCK_KEY = 73849102;
const MIGRATION_FILENAME_REGEX = /^(\d{3})_[a-z0-9_]+\.sql$/;

/**
 * Strips SQL `--` line comments and `/ * ... * /` block comments cleanly
 * so static safety checks inspect active executable DDL rather than documentation comments.
 */
function stripSqlComments(sql) {
  return String(sql || '')
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/--[^\r\n]*/g, '');
}

/**
 * Validates strict contiguous 3-digit sequential ordering (001, 002, ..., NNN)
 * with no gaps or duplicate prefixes.
 */
export function validateMigrationSequence(files) {
  const sqlFiles = [...files].filter((f) => f.endsWith('.sql')).sort();
  if (sqlFiles.length === 0) {
    throw new Error('No SQL migration files found.');
  }

  const seenNumbers = new Set();
  const parsed = sqlFiles.map((file) => {
    const match = MIGRATION_FILENAME_REGEX.exec(file);
    if (!match) {
      throw new Error(`Invalid migration filename "${file}": expected NNN_snake_case.sql.`);
    }
    const seq = Number(match[1]);
    if (seenNumbers.has(seq)) {
      throw new Error(`Duplicate migration sequence prefix ${match[1]} on file "${file}".`);
    }
    seenNumbers.add(seq);
    return { file, seq };
  });

  parsed.sort((a, b) => a.seq - b.seq);
  for (let i = 0; i < parsed.length; i += 1) {
    const expectedSeq = i + 1;
    if (parsed[i].seq !== expectedSeq) {
      throw new Error(
        `Migration sequence gap detected: expected ${String(expectedSeq).padStart(3, '0')}_*.sql before "${parsed[i].file}".`
      );
    }
  }
  return parsed.map((p) => p.file);
}

/**
 * Performs non-destructive local verification across all SQL files in the migrations directory:
 *  - Verifies strict sequence numbering.
 *  - Computes SHA-256 digests for auditability.
 *  - Verifies active DDL contains no destructive schema resets (`DROP DATABASE`, `DROP TABLE`, `TRUNCATE`).
 */
export async function verifyAllMigrationsValid(dir = defaultMigrationsDir) {
  const entries = await fs.readdir(dir);
  const orderedFiles = validateMigrationSequence(entries);
  const report = [];

  for (const file of orderedFiles) {
    const fullPath = path.join(dir, file);
    const sql = await fs.readFile(fullPath, 'utf8');
    const activeSql = stripSqlComments(sql).trim();
    if (!activeSql) {
      throw new Error(`Migration "${file}" contains no executable SQL.`);
    }
    if (/\b(DROP\s+DATABASE|TRUNCATE\s+TABLE|DROP\s+TABLE|DROP\s+SCHEMA)\b/i.test(activeSql)) {
      throw new Error(`Unsafe destructive DDL statement detected in active SQL of "${file}".`);
    }
    const sha256 = crypto.createHash('sha256').update(sql).digest('hex');
    report.push({
      version: file,
      sha256,
      bytes: Buffer.byteLength(sql, 'utf8'),
      hasRollbackGuidance: /ROLLBACK GUIDANCE/i.test(sql)
    });
  }

  return report;
}

/**
 * Resolves the database connection config for administrative schema migrations.
 * Prefers DIRECT_DATABASE_URL when explicitly supplied, and blocks accidental execution
 * against a Neon PgBouncer pooled (-pooler) endpoint.
 */
export function resolveMigrationConnectionConfig(config = env) {
  const hasDirectUrl = Boolean(config.directDatabaseUrl && config.directDatabaseUrl.trim());
  const connectionString = hasDirectUrl ? config.directDatabaseUrl.trim() : (config.databaseUrl || '').trim();
  const source = hasDirectUrl ? 'DIRECT_DATABASE_URL' : 'DATABASE_URL';

  if (!connectionString) {
    throw new Error('Migrations require DIRECT_DATABASE_URL (preferred) or DATABASE_URL to be configured.');
  }

  if (isNeonPooledUrl(connectionString)) {
    throw new Error(
      `${source} points to a Neon PgBouncer pooled (-pooler) host. ` +
        'Set DIRECT_DATABASE_URL to Neon\'s direct (unpooled) endpoint using the neondb_owner role before running migrations.'
    );
  }

  return {
    source,
    connectionString,
    ssl: shouldUseSsl(connectionString, config.dbSsl),
    max: 1,
    idleTimeoutMillis: 10000,
    connectionTimeoutMillis: config.dbConnectionTimeoutMs || 15000,
    allowExitOnIdle: true
  };
}

/**
 * Read-only non-destructive status and preflight inspection against PostgreSQL / Neon.
 * Does NOT create tables or modify any rows.
 */
export async function getMigrationStatusAndPreflight(
  config = env,
  { migrationsDir = defaultMigrationsDir, poolFactory = createPool } = {}
) {
  const migrationManifest = await verifyAllMigrationsValid(migrationsDir);
  const migrationPoolConfig = resolveMigrationConnectionConfig(config);
  const migrationPool = poolFactory(migrationPoolConfig);

  try {
    const metaRes = await migrationPool.query(`SELECT version() AS pg_version, current_database() AS db_name, current_user AS db_user`);
    const meta = metaRes.rows[0] || {};

    let schemaMigrationsExists = false;
    let applied = [];
    const existsRes = await migrationPool.query(
      `SELECT EXISTS (
         SELECT 1 FROM information_schema.tables
         WHERE table_schema = 'public' AND table_name = 'schema_migrations'
       ) AS present`
    );
    schemaMigrationsExists = Boolean(existsRes.rows[0]?.present);

    if (schemaMigrationsExists) {
      const appliedRes = await migrationPool.query(
        `SELECT version, applied_at FROM schema_migrations ORDER BY version ASC`
      );
      applied = appliedRes.rows.map((r) => ({
        version: r.version,
        appliedAt: r.applied_at ? new Date(r.applied_at).toISOString() : null
      }));
    }

    const appliedSet = new Set(applied.map((a) => a.version));
    const pending = migrationManifest
      .map((m) => m.version)
      .filter((version) => !appliedSet.has(version));

    // Read-only data compatibility checks prior to 003-006
    const checks = {};
    try {
      const countsRes = await migrationPool.query(`
        SELECT
          (SELECT COUNT(*)::int FROM users) AS users_count,
          (SELECT COUNT(*)::int FROM documents) AS documents_count,
          (SELECT COUNT(*)::int FROM assistance_requests) AS requests_count,
          (SELECT COUNT(*)::int FROM contact_requests) AS contact_requests_count,
          (SELECT COUNT(*)::int FROM contact_consents) AS contact_consents_count,
          (SELECT COUNT(*)::int FROM documents WHERE LOWER(mime_type) = 'application/pdf') AS pre_pdf_docs_count
      `);
      checks.tableCounts = countsRes.rows[0] || null;
    } catch {
      checks.tableCounts = null;
    }

    return {
      connectionSource: migrationPoolConfig.source,
      database: meta.db_name || null,
      role: meta.db_user || null,
      postgresVersion: meta.pg_version || null,
      schemaMigrationsExists,
      applied,
      pending,
      manifest: migrationManifest,
      checks
    };
  } finally {
    await migrationPool.end();
  }
}

export async function runMigrations(
  config = env,
  { migrationsDir = defaultMigrationsDir, poolFactory = createPool } = {}
) {
  const migrationManifest = await verifyAllMigrationsValid(migrationsDir);
  const migrationPoolConfig = resolveMigrationConnectionConfig(config);
  const migrationPool = poolFactory(migrationPoolConfig);

  let lockAcquired = false;
  try {
    console.log(`[migrate] Using ${migrationPoolConfig.source} for administrative migrations.`);

    await migrationPool.query('SELECT pg_advisory_lock($1)', [MIGRATION_LOCK_KEY]);
    lockAcquired = true;

    await migrationPool.query(`
      CREATE TABLE IF NOT EXISTS schema_migrations (
        version TEXT PRIMARY KEY,
        applied_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
      );
    `);

    const appliedRes = await migrationPool.query('SELECT version FROM schema_migrations');
    const applied = new Set(appliedRes.rows.map((r) => r.version));
    const newlyApplied = [];

    for (const item of migrationManifest) {
      const file = item.version;
      if (applied.has(file)) {
        console.log(`[migrate] Skipping already applied migration: ${file}`);
        continue;
      }
      const sql = await fs.readFile(path.join(migrationsDir, file), 'utf8');
      console.log(`[migrate] Applying ${file}...`);
      await withTransaction(async (client) => {
        await client.query(sql);
        await client.query('INSERT INTO schema_migrations (version) VALUES ($1)', [file]);
      }, migrationPool);
      newlyApplied.push(file);
      console.log(`[migrate] Applied ${file}`);
    }

    return {
      connectionSource: migrationPoolConfig.source,
      alreadyApplied: [...applied],
      newlyApplied
    };
  } finally {
    if (lockAcquired) {
      await migrationPool.query('SELECT pg_advisory_unlock($1)', [MIGRATION_LOCK_KEY]).catch(() => {});
    }
    await migrationPool.end();
  }
}

const isDirectExecution =
  process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);

if (isDirectExecution) {
  const args = new Set(process.argv.slice(2));
  if (args.has('--verify-files')) {
    verifyAllMigrationsValid()
      .then((manifest) => {
        console.log(JSON.stringify({ ok: true, count: manifest.length, manifest }, null, 2));
        process.exit(0);
      })
      .catch((err) => {
        console.error('[migrate] File verification failed:', err?.message || err);
        process.exit(1);
      });
  } else if (args.has('--status') || args.has('--preflight')) {
    getMigrationStatusAndPreflight()
      .then((status) => {
        console.log(JSON.stringify(status, null, 2));
        process.exit(0);
      })
      .catch((err) => {
        console.error('[migrate] Preflight check failed:', err?.message || err);
        process.exit(1);
      });
  } else {
    runMigrations()
      .then(() => {
        console.log('[migrate] All migrations up to date.');
        process.exit(0);
      })
      .catch((err) => {
        console.error('[migrate] Migration failed:', err?.message || err);
        process.exit(1);
      });
  }
}
