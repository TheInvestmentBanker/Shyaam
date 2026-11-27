/**
 * Post-migration verification script — strictly READ-ONLY.
 * Verifies schema_migrations 001-006, new tables, columns, constraints, indexes,
 * remote_config entries, and shyaam_app runtime privileges.
 *
 * Usage (from backend directory):
 *   node scripts/verify-migration.js
 *
 * Requires DIRECT_DATABASE_URL in process.env or .env file.
 * Does NOT write, modify, or delete any data.
 */
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import pg from 'pg';

/**
 * Parses PostgreSQL privilege aggregation results safely.
 *
 * `information_schema.role_table_grants.privilege_type` and
 * `information_schema.role_usage_grants.privilege_type` use the domain type
 * `information_schema.character_data`. Without an explicit `::text` cast,
 * `array_agg(p.privilege_type)` returns `information_schema.character_data[]`,
 * whose OID has no built-in parser in `pg-types`, causing `node-postgres` to
 * return the raw PostgreSQL array literal string (e.g. `"{DELETE,INSERT}"` or
 * `"{NULL}"`) instead of a JS Array.
 *
 * Accepts native JS arrays (`text[]`), PostgreSQL array literal strings, or
 * null/undefined, and returns a normalized array of non-empty privilege names.
 */
export function parsePrivilegeList(rawPrivileges) {
  if (rawPrivileges === null || rawPrivileges === undefined) {
    return [];
  }

  if (Array.isArray(rawPrivileges)) {
    return rawPrivileges
      .filter((item) => typeof item === 'string' && item.trim().length > 0)
      .map((item) => item.trim());
  }

  if (typeof rawPrivileges !== 'string') {
    throw new TypeError(`Unexpected privilege list type: ${typeof rawPrivileges}`);
  }

  const trimmed = rawPrivileges.trim();
  if (!trimmed.startsWith('{') || !trimmed.endsWith('}')) {
    throw new TypeError(`Unexpected PostgreSQL privilege array literal: ${trimmed}`);
  }

  const inner = trimmed.slice(1, -1);
  if (inner.length === 0) {
    return [];
  }

  const items = [];
  let current = '';
  let inQuotes = false;
  let wasQuoted = false;
  let escaped = false;

  for (let i = 0; i < inner.length; i += 1) {
    const ch = inner[i];

    if (escaped) {
      current += ch;
      escaped = false;
      continue;
    }

    if (inQuotes) {
      if (ch === '\\') {
        escaped = true;
      } else if (ch === '"') {
        if (inner[i + 1] === '"') {
          current += '"';
          i += 1;
        } else {
          inQuotes = false;
        }
      } else {
        current += ch;
      }
      continue;
    }

    if (ch === '"') {
      inQuotes = true;
      wasQuoted = true;
      continue;
    }

    if (ch === ',') {
      if (wasQuoted || (current.trim().length > 0 && current.trim().toUpperCase() !== 'NULL')) {
        const value = current.trim();
        if (value.length > 0) items.push(value);
      }
      current = '';
      wasQuoted = false;
      continue;
    }

    current += ch;
  }

  if (inQuotes) {
    throw new TypeError(`Unterminated quoted element in PostgreSQL privilege array literal: ${trimmed}`);
  }

  if (wasQuoted || (current.trim().length > 0 && current.trim().toUpperCase() !== 'NULL')) {
    const value = current.trim();
    if (value.length > 0) items.push(value);
  }

  return items;
}

/**
 * Least-privilege runtime permission matrix genuinely required by `shyaam_app`
 * across `backend/src/`.
 *
 * - `audit_events`: append-only (`SELECT, INSERT`).
 * - `documents`: supports hard delete (`SELECT, INSERT, DELETE`), no `UPDATE`.
 * - Transactional / user tables: soft-delete / status updates (`SELECT, INSERT, UPDATE`), no `DELETE`.
 * - `schema_migrations`: excluded (no runtime privilege required).
 */
export const REQUIRED_RUNTIME_TABLE_PRIVILEGES = Object.freeze({
  assistance_requests: ['SELECT', 'INSERT', 'UPDATE'],
  audit_events: ['SELECT', 'INSERT'],
  contact_consents: ['SELECT', 'INSERT', 'UPDATE'],
  contact_requests: ['SELECT', 'INSERT', 'UPDATE'],
  documents: ['SELECT', 'INSERT', 'DELETE'],
  refresh_tokens: ['SELECT', 'INSERT', 'UPDATE'],
  remote_config: ['SELECT', 'INSERT', 'UPDATE'],
  request_contact_preferences: ['SELECT', 'INSERT', 'UPDATE'],
  users: ['SELECT', 'INSERT', 'UPDATE']
});

export async function runPostMigrationVerification(query) {
  const results = {};
  let exitCode = 0;

  function record(name, status, detail = null) {
    results[name] = { status, ...(detail !== null && detail !== undefined ? { detail } : {}) };
    if (status === 'FAIL') exitCode = 1;
  }

  // ── 0. Connection metadata (redacted) ──────────────────────────────
  const metaRes = await query(`SELECT current_database() AS db, current_user AS role, version() AS pg`);
  const meta = metaRes.rows[0];
  record('connection', 'PASS', {
    database: meta.db,
    role: meta.role,
    postgres: meta.pg.split(',')[0]
  });

  // ── 1. schema_migrations 001–006 ──────────────────────────────────
  const smRes = await query(`SELECT version, applied_at FROM schema_migrations ORDER BY version ASC`);
  const applied = smRes.rows.map(r => ({ version: r.version, applied_at: r.applied_at }));
  const expectedVersions = [
    '001_initial_schema.sql',
    '002_moderation_and_multi_images.sql',
    '003_contact_preferences_and_consent.sql',
    '004_cloudinary_and_pdf_attachments.sql',
    '005_helper_bill_visibility.sql',
    '006_admin_ops_centre.sql'
  ];
  const appliedVersions = applied.map(a => a.version);
  const allPresent = expectedVersions.every(v => appliedVersions.includes(v));
  const extraVersions = appliedVersions.filter(v => !expectedVersions.includes(v));
  record('schema_migrations_001_to_006', allPresent ? 'PASS' : 'FAIL', {
    expected: expectedVersions.length,
    found: applied.length,
    versions: applied,
    ...(extraVersions.length > 0 ? { unexpected: extraVersions } : {})
  });

  // ── 2a. request_contact_preferences table exists ──────────────────
  const rcpRes = await query(`
    SELECT column_name, data_type, is_nullable, column_default
    FROM information_schema.columns
    WHERE table_schema = 'public' AND table_name = 'request_contact_preferences'
    ORDER BY ordinal_position
  `);
  record('request_contact_preferences_exists', rcpRes.rows.length > 0 ? 'PASS' : 'FAIL', {
    columns: rcpRes.rows.map(r => ({ name: r.column_name, type: r.data_type, nullable: r.is_nullable, default: r.column_default }))
  });

  // ── 2b. contact_consents new columns ──────────────────────────────
  const ccRes = await query(`
    SELECT column_name, data_type, is_nullable, column_default
    FROM information_schema.columns
    WHERE table_schema = 'public' AND table_name = 'contact_consents'
      AND column_name IN ('assistance_request_id', 'donor_id', 'shared_methods')
    ORDER BY ordinal_position
  `);
  const ccCols = ccRes.rows.map(r => r.column_name);
  const ccExpected = ['assistance_request_id', 'donor_id', 'shared_methods'];
  const ccAllPresent = ccExpected.every(c => ccCols.includes(c));
  record('contact_consents_new_columns', ccAllPresent ? 'PASS' : 'FAIL', {
    expected: ccExpected,
    found: ccRes.rows.map(r => ({ name: r.column_name, type: r.data_type, nullable: r.is_nullable }))
  });

  // ── 2c. documents supports cloudinary storage provider ────────────
  const spRes = await query(`
    SELECT pg_get_constraintdef(oid) AS def
    FROM pg_constraint
    WHERE conrelid = 'documents'::regclass
      AND conname = 'documents_storage_provider_check'
  `);
  const spDef = spRes.rows[0]?.def || '';
  const hasCloudinary = spDef.toLowerCase().includes('cloudinary');
  record('documents_cloudinary_storage_provider', hasCloudinary ? 'PASS' : 'FAIL', {
    constraint_def: spDef || 'NOT FOUND'
  });

  // ── 2d. documents — cloudinary columns ────────────────────────────
  const docColsRes = await query(`
    SELECT column_name, data_type, is_nullable
    FROM information_schema.columns
    WHERE table_schema = 'public' AND table_name = 'documents'
      AND column_name IN (
        'attachment_kind', 'cloudinary_resource_type', 'cloudinary_delivery_type',
        'cloudinary_format', 'cloudinary_master_key', 'cloudinary_display_key',
        'cloudinary_thumbnail_key', 'pdf_page_count', 'width', 'height',
        'metadata_stripped'
      )
    ORDER BY ordinal_position
  `);
  const docExpected = [
    'attachment_kind', 'cloudinary_resource_type', 'cloudinary_delivery_type',
    'cloudinary_format', 'cloudinary_master_key', 'cloudinary_display_key',
    'cloudinary_thumbnail_key', 'pdf_page_count', 'width', 'height',
    'metadata_stripped'
  ];
  const docFound = docColsRes.rows.map(r => r.column_name);
  const docAllPresent = docExpected.every(c => docFound.includes(c));
  record('documents_cloudinary_columns', docAllPresent ? 'PASS' : 'FAIL', {
    expected: docExpected,
    found: docColsRes.rows.map(r => ({ name: r.column_name, type: r.data_type, nullable: r.is_nullable }))
  });

  // ── 2e. PDF page-count constraint ─────────────────────────────────
  const pdfConstraintRes = await query(`
    SELECT conname, pg_get_constraintdef(oid) AS def
    FROM pg_constraint
    WHERE conrelid = 'documents'::regclass
      AND conname = 'documents_pdf_page_count_check'
  `);
  record('pdf_page_count_constraint', pdfConstraintRes.rows.length > 0 ? 'PASS' : 'FAIL', {
    constraint: pdfConstraintRes.rows[0]?.def || 'NOT FOUND'
  });

  // ── 2f. One-PDF-per-request index ─────────────────────────────────
  const pdfIdxRes = await query(`
    SELECT indexname, indexdef
    FROM pg_indexes
    WHERE schemaname = 'public' AND indexname = 'idx_documents_one_pdf_per_request'
  `);
  record('idx_documents_one_pdf_per_request', pdfIdxRes.rows.length > 0 ? 'PASS' : 'FAIL', {
    indexdef: pdfIdxRes.rows[0]?.indexdef || 'NOT FOUND'
  });

  // ── 2g. assistance_requests.helper_bill_visibility ────────────────
  const hbvRes = await query(`
    SELECT column_name, data_type, is_nullable, column_default
    FROM information_schema.columns
    WHERE table_schema = 'public' AND table_name = 'assistance_requests'
      AND column_name = 'helper_bill_visibility'
  `);
  const hbvOk = hbvRes.rows.length > 0;
  const hbvDefault = hbvRes.rows[0]?.column_default;
  record('helper_bill_visibility', hbvOk ? 'PASS' : 'FAIL', {
    ...(hbvOk ? {
      type: hbvRes.rows[0].data_type,
      nullable: hbvRes.rows[0].is_nullable,
      default: hbvDefault
    } : { error: 'Column not found' })
  });

  // helper_bill_visibility index
  const hbvIdxRes = await query(`
    SELECT indexname, indexdef FROM pg_indexes
    WHERE schemaname = 'public' AND indexname = 'idx_requests_helper_bill_visibility'
  `);
  record('idx_requests_helper_bill_visibility', hbvIdxRes.rows.length > 0 ? 'PASS' : 'FAIL', {
    indexdef: hbvIdxRes.rows[0]?.indexdef || 'NOT FOUND'
  });

  // helper_bill_visibility_updated_at column
  const hbvuaRes = await query(`
    SELECT column_name, data_type, is_nullable
    FROM information_schema.columns
    WHERE table_schema = 'public' AND table_name = 'assistance_requests'
      AND column_name = 'helper_bill_visibility_updated_at'
  `);
  record('helper_bill_visibility_updated_at', hbvuaRes.rows.length > 0 ? 'PASS' : 'FAIL', {
    ...(hbvuaRes.rows.length > 0 ? {
      type: hbvuaRes.rows[0].data_type,
      nullable: hbvuaRes.rows[0].is_nullable
    } : { error: 'Column not found' })
  });

  // ── 2h. users.admin_role ──────────────────────────────────────────
  const arRes = await query(`
    SELECT column_name, data_type, is_nullable, column_default
    FROM information_schema.columns
    WHERE table_schema = 'public' AND table_name = 'users'
      AND column_name = 'admin_role'
  `);
  record('users_admin_role', arRes.rows.length > 0 ? 'PASS' : 'FAIL', {
    ...(arRes.rows.length > 0 ? {
      type: arRes.rows[0].data_type,
      nullable: arRes.rows[0].is_nullable,
      default: arRes.rows[0].column_default
    } : { error: 'Column not found' })
  });

  // admin_role index
  const arIdxRes = await query(`
    SELECT indexname, indexdef FROM pg_indexes
    WHERE schemaname = 'public' AND indexname = 'idx_users_admin_role'
  `);
  record('idx_users_admin_role', arIdxRes.rows.length > 0 ? 'PASS' : 'FAIL', {
    indexdef: arIdxRes.rows[0]?.indexdef || 'NOT FOUND'
  });

  // ── 2i. audit_events type+time index ──────────────────────────────
  const aeIdxRes = await query(`
    SELECT indexname, indexdef FROM pg_indexes
    WHERE schemaname = 'public' AND indexname = 'idx_audit_events_type_time'
  `);
  record('idx_audit_events_type_time', aeIdxRes.rows.length > 0 ? 'PASS' : 'FAIL', {
    indexdef: aeIdxRes.rows[0]?.indexdef || 'NOT FOUND'
  });

  // ── 2j. remote_config ops_thresholds entry ────────────────────────
  const rcRes = await query(`SELECT key, value FROM remote_config WHERE key = 'ops_thresholds'`);
  const rcOk = rcRes.rows.length > 0;
  let parsedValue = null;
  if (rcOk) {
    try { parsedValue = JSON.parse(rcRes.rows[0].value); } catch { parsedValue = rcRes.rows[0].value; }
  }
  record('remote_config_ops_thresholds', rcOk ? 'PASS' : 'FAIL', {
    ...(rcOk ? { value: parsedValue } : { error: 'Key not found' })
  });

  // ── 3. Data integrity — row counts ────────────────────────────────
  const countsRes = await query(`
    SELECT
      (SELECT COUNT(*)::int FROM users) AS users,
      (SELECT COUNT(*)::int FROM assistance_requests) AS requests,
      (SELECT COUNT(*)::int FROM documents) AS documents,
      (SELECT COUNT(*)::int FROM contact_requests) AS contact_requests,
      (SELECT COUNT(*)::int FROM contact_consents) AS contact_consents,
      (SELECT COUNT(*)::int FROM request_contact_preferences) AS request_contact_preferences,
      (SELECT COUNT(*)::int FROM audit_events) AS audit_events,
      (SELECT COUNT(*)::int FROM remote_config) AS remote_config
  `);
  record('data_integrity_row_counts', 'PASS', countsRes.rows[0]);

  // ── 4. shyaam_app runtime privileges ──────────────────────────────
  // Check if shyaam_app role exists
  const roleRes = await query(`SELECT 1 FROM pg_roles WHERE rolname = 'shyaam_app'`);
  const roleExists = roleRes.rows.length > 0;

  if (!roleExists) {
    record('shyaam_app_role_exists', 'FAIL', { error: 'Role shyaam_app does not exist in this database' });
  } else {
    record('shyaam_app_role_exists', 'PASS');

    // Check table-level privileges for shyaam_app on all public tables.
    // Cast privilege_type::text so pg returns text[] (OID 1009) rather than
    // information_schema.character_data[] (unregistered domain array OID -> string),
    // and also normalize via parsePrivilegeList for driver/mock resilience.
    const privRes = await query(`
      SELECT
        t.table_name,
        COALESCE(
          array_agg(DISTINCT p.privilege_type::text ORDER BY p.privilege_type::text)
            FILTER (WHERE p.privilege_type IS NOT NULL),
          ARRAY[]::text[]
        ) AS privileges
      FROM information_schema.tables t
      LEFT JOIN information_schema.role_table_grants p
        ON p.table_name = t.table_name
        AND p.table_schema = t.table_schema
        AND p.grantee = 'shyaam_app'
      WHERE t.table_schema = 'public'
        AND t.table_type = 'BASE TABLE'
      GROUP BY t.table_name
      ORDER BY t.table_name
    `);

    const privilegeMap = {};
    for (const row of privRes.rows) {
      privilegeMap[row.table_name] = parsePrivilegeList(row.privileges);
    }

    const tablesNeedingGrants = [];
    for (const [tableName, requiredPrivs] of Object.entries(REQUIRED_RUNTIME_TABLE_PRIVILEGES)) {
      const has = privilegeMap[tableName] || [];
      const missing = requiredPrivs.filter((p) => !has.includes(p));
      if (missing.length > 0) {
        tablesNeedingGrants.push({
          table: tableName,
          required: requiredPrivs,
          has,
          missing
        });
      }
    }

    record('shyaam_app_table_privileges', tablesNeedingGrants.length === 0 ? 'PASS' : 'FAIL', {
      required_matrix: REQUIRED_RUNTIME_TABLE_PRIVILEGES,
      all_tables: privilegeMap,
      ...(tablesNeedingGrants.length > 0 ? { tables_needing_grants: tablesNeedingGrants } : {})
    });

    // Check sequence privileges (for serial/identity columns)
    const seqPrivRes = await query(`
      SELECT
        s.sequence_name,
        COALESCE(
          array_agg(DISTINCT p.privilege_type::text ORDER BY p.privilege_type::text)
            FILTER (WHERE p.privilege_type IS NOT NULL),
          ARRAY[]::text[]
        ) AS privileges
      FROM information_schema.sequences s
      LEFT JOIN information_schema.role_usage_grants p
        ON p.object_name = s.sequence_name
        AND p.object_schema = s.sequence_schema
        AND p.grantee = 'shyaam_app'
      WHERE s.sequence_schema = 'public'
      GROUP BY s.sequence_name
      ORDER BY s.sequence_name
    `);

    const seqMap = {};
    const seqsNeedingGrants = [];
    for (const row of seqPrivRes.rows) {
      const privs = parsePrivilegeList(row.privileges);
      seqMap[row.sequence_name] = privs;
      if (privs.length === 0 || !privs.includes('USAGE')) {
        seqsNeedingGrants.push({ sequence: row.sequence_name, has: privs, missing: ['USAGE'] });
      }
    }

    record('shyaam_app_sequence_privileges', seqsNeedingGrants.length === 0 ? 'PASS' : 'FAIL', {
      all_sequences: seqMap,
      ...(seqsNeedingGrants.length > 0 ? { sequences_needing_grants: seqsNeedingGrants } : {})
    });

    // Generate exact minimal grant SQL if needed (never executed by this read-only script)
    if (tablesNeedingGrants.length > 0 || seqsNeedingGrants.length > 0) {
      const grantStatements = [];
      for (const t of tablesNeedingGrants) {
        grantStatements.push(`GRANT ${t.missing.join(', ')} ON TABLE public.${t.table} TO shyaam_app;`);
      }
      for (const s of seqsNeedingGrants) {
        grantStatements.push(`GRANT ${s.missing.join(', ')} ON SEQUENCE public.${s.sequence} TO shyaam_app;`);
      }
      record('required_grant_sql', 'ACTION_REQUIRED', {
        note: 'Execute these minimal grants as neondb_owner to enable shyaam_app runtime access',
        statements: grantStatements
      });
    }
  }

  // ── 5. All public tables summary ──────────────────────────────────
  const allTablesRes = await query(`
    SELECT table_name FROM information_schema.tables
    WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
    ORDER BY table_name
  `);
  record('all_public_tables', 'PASS', allTablesRes.rows.map(r => r.table_name));

  // ── 6. All constraints on key tables ──────────────────────────────
  const constraintsRes = await query(`
    SELECT conrelid::regclass::text AS table_name, conname, contype,
           pg_get_constraintdef(oid) AS def
    FROM pg_constraint
    WHERE conrelid::regclass::text IN (
      'documents', 'assistance_requests', 'users',
      'request_contact_preferences', 'contact_consents'
    )
    ORDER BY conrelid::regclass::text, conname
  `);
  const constraintsByTable = {};
  for (const r of constraintsRes.rows) {
    if (!constraintsByTable[r.table_name]) constraintsByTable[r.table_name] = [];
    constraintsByTable[r.table_name].push({ name: r.conname, type: r.contype, def: r.def });
  }
  record('key_table_constraints', 'PASS', constraintsByTable);

  return { results, exitCode };
}

async function runCli() {
  // Load .env if present
  try { await import('dotenv/config'); } catch { /* env vars provided externally */ }

  const connectionString = (process.env.DIRECT_DATABASE_URL || process.env.DATABASE_URL || '').trim();
  if (!connectionString) {
    console.error('ERROR: DIRECT_DATABASE_URL or DATABASE_URL must be set.');
    process.exit(1);
  }

  const useSsl = connectionString.includes('.neon.tech') || connectionString.includes('sslmode=require');
  const pool = new pg.Pool({
    connectionString,
    ssl: useSsl ? { rejectUnauthorized: false } : false,
    max: 1,
    idleTimeoutMillis: 10000,
    connectionTimeoutMillis: 20000,
    allowExitOnIdle: true
  });

  let exitCode = 0;
  try {
    const out = await runPostMigrationVerification((sql, params) => pool.query(sql, params));
    exitCode = out.exitCode;
    console.log(JSON.stringify(out.results, null, 2));
  } catch (err) {
    console.error('VERIFICATION FAILED:', err.message);
    process.exitCode = 2;
    return;
  } finally {
    await pool.end();
  }

  process.exit(exitCode);
}

const isDirectExecution =
  process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);

if (isDirectExecution) {
  runCli();
}
