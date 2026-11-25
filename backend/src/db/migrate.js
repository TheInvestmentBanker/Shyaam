import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { env } from '../config/env.js';
import { createPool, isNeonPooledUrl, shouldUseSsl, withTransaction } from './pool.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const migrationsDir = path.resolve(__dirname, '../../migrations');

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

export async function runMigrations(config = env) {
  const migrationPoolConfig = resolveMigrationConnectionConfig(config);
  const migrationPool = createPool(migrationPoolConfig);

  try {
    console.log(`[migrate] Using ${migrationPoolConfig.source} for administrative migrations.`);

    const files = (await fs.readdir(migrationsDir))
      .filter((f) => f.endsWith('.sql'))
      .sort();

    await migrationPool.query(`
      CREATE TABLE IF NOT EXISTS schema_migrations (
        version TEXT PRIMARY KEY,
        applied_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
      );
    `);

    const appliedRes = await migrationPool.query('SELECT version FROM schema_migrations');
    const applied = new Set(appliedRes.rows.map((r) => r.version));

    for (const file of files) {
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
      console.log(`[migrate] Applied ${file}`);
    }
  } finally {
    await migrationPool.end();
  }
}

const isDirectExecution =
  process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);

if (isDirectExecution) {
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
