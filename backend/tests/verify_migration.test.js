import test from 'node:test';
import assert from 'node:assert/strict';

import {
  parsePrivilegeList,
  REQUIRED_RUNTIME_TABLE_PRIVILEGES,
  runPostMigrationVerification
} from '../scripts/verify-migration.js';

function createBaseMockQuery(tablePrivilegeRows, sequencePrivilegeRows = []) {
  return async (sql) => {
    const s = String(sql);

    // Verification must remain strictly read-only
    assert.equal(/\b(GRANT|REVOKE|INSERT|UPDATE|DELETE|ALTER|CREATE|DROP|TRUNCATE)\b/i.test(s), false);

    if (s.includes('current_database()')) {
      return { rows: [{ db: 'neondb', role: 'neondb_owner', pg: 'PostgreSQL 18.0' }] };
    }
    if (s.includes('FROM schema_migrations')) {
      return {
        rows: [
          '001_initial_schema.sql',
          '002_moderation_and_multi_images.sql',
          '003_contact_preferences_and_consent.sql',
          '004_cloudinary_and_pdf_attachments.sql',
          '005_helper_bill_visibility.sql',
          '006_admin_ops_centre.sql'
        ].map((version) => ({ version, applied_at: '2026-11-28T00:00:00.000Z' }))
      };
    }
    if (s.includes("table_name = 'request_contact_preferences'")) {
      return { rows: [{ column_name: 'request_id', data_type: 'uuid', is_nullable: 'NO', column_default: null }] };
    }
    if (s.includes("table_name = 'contact_consents'")) {
      return {
        rows: ['assistance_request_id', 'donor_id', 'shared_methods'].map((column_name) => ({
          column_name,
          data_type: 'text',
          is_nullable: 'YES',
          column_default: null
        }))
      };
    }
    if (s.includes("conname = 'documents_storage_provider_check'")) {
      return { rows: [{ def: "CHECK (storage_provider IN ('local_private', 'oracle_s3', 'cloudinary'))" }] };
    }
    if (s.includes("table_name = 'documents'") && s.includes('cloudinary_master_key')) {
      return {
        rows: [
          'attachment_kind', 'cloudinary_resource_type', 'cloudinary_delivery_type',
          'cloudinary_format', 'cloudinary_master_key', 'cloudinary_display_key',
          'cloudinary_thumbnail_key', 'pdf_page_count', 'width', 'height',
          'metadata_stripped'
        ].map((column_name) => ({ column_name, data_type: 'text', is_nullable: 'YES' }))
      };
    }
    if (s.includes("conname = 'documents_pdf_page_count_check'")) {
      return { rows: [{ conname: 'documents_pdf_page_count_check', def: 'CHECK (pdf_page_count BETWEEN 1 AND 10)' }] };
    }
    if (s.includes("indexname = 'idx_documents_one_pdf_per_request'")) {
      return { rows: [{ indexname: 'idx_documents_one_pdf_per_request', indexdef: 'CREATE UNIQUE INDEX ...' }] };
    }
    if (s.includes("column_name = 'helper_bill_visibility'")) {
      return { rows: [{ column_name: 'helper_bill_visibility', data_type: 'boolean', is_nullable: 'NO', column_default: 'false' }] };
    }
    if (s.includes("indexname = 'idx_requests_helper_bill_visibility'")) {
      return { rows: [{ indexname: 'idx_requests_helper_bill_visibility', indexdef: 'CREATE INDEX ...' }] };
    }
    if (s.includes("column_name = 'helper_bill_visibility_updated_at'")) {
      return { rows: [{ column_name: 'helper_bill_visibility_updated_at', data_type: 'timestamp with time zone', is_nullable: 'YES' }] };
    }
    if (s.includes("column_name = 'admin_role'")) {
      return { rows: [{ column_name: 'admin_role', data_type: 'text', is_nullable: 'YES', column_default: null }] };
    }
    if (s.includes("indexname = 'idx_users_admin_role'")) {
      return { rows: [{ indexname: 'idx_users_admin_role', indexdef: 'CREATE INDEX ...' }] };
    }
    if (s.includes("indexname = 'idx_audit_events_type_time'")) {
      return { rows: [{ indexname: 'idx_audit_events_type_time', indexdef: 'CREATE INDEX ...' }] };
    }
    if (s.includes("FROM remote_config WHERE key = 'ops_thresholds'")) {
      return { rows: [{ key: 'ops_thresholds', value: { storageUsedMbWarning: 2048 } }] };
    }
    if (s.includes('data_integrity') || s.includes('AS users')) {
      return { rows: [{ users: 2, requests: 1, documents: 1 }] };
    }
    if (s.includes("rolname = 'shyaam_app'")) {
      return { rows: [{ '?column?': 1 }] };
    }
    if (s.includes('FROM information_schema.tables t') && s.includes('role_table_grants')) {
      assert.match(s, /p\.privilege_type::text/);
      return { rows: tablePrivilegeRows };
    }
    if (s.includes('FROM information_schema.sequences s')) {
      assert.match(s, /p\.privilege_type::text/);
      return { rows: sequencePrivilegeRows };
    }
    if (s.includes('FROM information_schema.tables') && s.includes("table_type = 'BASE TABLE'")) {
      return { rows: [{ table_name: 'users' }, { table_name: 'request_contact_preferences' }] };
    }
    if (s.includes('FROM pg_constraint')) {
      return { rows: [] };
    }
    return { rows: [] };
  };
}

test('parsePrivilegeList parses PostgreSQL domain-array literal strings, native text[] arrays, and empty/NULL results', () => {
  assert.deepEqual(
    parsePrivilegeList('{DELETE,INSERT,SELECT,UPDATE}'),
    ['DELETE', 'INSERT', 'SELECT', 'UPDATE']
  );
  assert.deepEqual(parsePrivilegeList('{USAGE}'), ['USAGE']);
  assert.deepEqual(parsePrivilegeList('{NULL}'), []);
  assert.deepEqual(parsePrivilegeList('{}'), []);
  assert.deepEqual(parsePrivilegeList('{"SELECT","INSERT"}'), ['SELECT', 'INSERT']);
  assert.deepEqual(parsePrivilegeList('{"WITH,COMMA",NULL,UPDATE}'), ['WITH,COMMA', 'UPDATE']);

  assert.deepEqual(
    parsePrivilegeList(['DELETE', 'INSERT', 'SELECT', 'UPDATE']),
    ['DELETE', 'INSERT', 'SELECT', 'UPDATE']
  );
  assert.deepEqual(parsePrivilegeList([null, 'SELECT', null]), ['SELECT']);
  assert.deepEqual(parsePrivilegeList([]), []);

  assert.deepEqual(parsePrivilegeList(null), []);
  assert.deepEqual(parsePrivilegeList(undefined), []);

  assert.throws(() => parsePrivilegeList('SELECT'), TypeError);
  assert.throws(() => parsePrivilegeList(42), TypeError);
});

test('REQUIRED_RUNTIME_TABLE_PRIVILEGES defines the exact least-privilege per-table matrix', () => {
  assert.deepEqual(REQUIRED_RUNTIME_TABLE_PRIVILEGES, {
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
  assert.equal('schema_migrations' in REQUIRED_RUNTIME_TABLE_PRIVILEGES, false);
});

test('runPostMigrationVerification passes when Neon matches exact least-privilege permissions without flagging absent DELETE/UPDATE', async () => {
  const mockQuery = createBaseMockQuery([
    { table_name: 'assistance_requests', privileges: ['INSERT', 'SELECT', 'UPDATE'] },
    { table_name: 'audit_events', privileges: ['INSERT', 'SELECT'] },
    { table_name: 'contact_consents', privileges: ['INSERT', 'SELECT', 'UPDATE'] },
    { table_name: 'contact_requests', privileges: ['INSERT', 'SELECT', 'UPDATE'] },
    { table_name: 'documents', privileges: ['DELETE', 'INSERT', 'SELECT'] },
    { table_name: 'refresh_tokens', privileges: ['INSERT', 'SELECT', 'UPDATE'] },
    { table_name: 'remote_config', privileges: ['INSERT', 'SELECT', 'UPDATE'] },
    { table_name: 'request_contact_preferences', privileges: ['INSERT', 'SELECT', 'UPDATE'] },
    { table_name: 'schema_migrations', privileges: [] },
    { table_name: 'users', privileges: ['INSERT', 'SELECT', 'UPDATE'] }
  ]);

  const { results, exitCode } = await runPostMigrationVerification(mockQuery);

  assert.equal(exitCode, 0);
  assert.equal(results.schema_migrations_001_to_006.status, 'PASS');
  assert.equal(results.documents_cloudinary_columns.status, 'PASS');
  assert.equal(results.shyaam_app_table_privileges.status, 'PASS');
  assert.equal(results.shyaam_app_sequence_privileges.status, 'PASS');
  assert.equal(results.required_grant_sql, undefined);
});

test('runPostMigrationVerification reports only genuinely missing privileges under the least-privilege matrix and emits minimal GRANT SQL', async () => {
  const mockQuery = createBaseMockQuery(
    [
      { table_name: 'assistance_requests', privileges: '{INSERT,SELECT,UPDATE}' },
      { table_name: 'audit_events', privileges: '{SELECT}' },
      { table_name: 'contact_consents', privileges: ['INSERT', 'SELECT', 'UPDATE'] },
      { table_name: 'contact_requests', privileges: '{INSERT,SELECT,UPDATE}' },
      { table_name: 'documents', privileges: '{INSERT,SELECT}' },
      { table_name: 'refresh_tokens', privileges: '{INSERT,SELECT,UPDATE}' },
      { table_name: 'remote_config', privileges: '{INSERT,SELECT,UPDATE}' },
      { table_name: 'request_contact_preferences', privileges: '{NULL}' },
      { table_name: 'schema_migrations', privileges: '{NULL}' },
      { table_name: 'users', privileges: '{INSERT,SELECT,UPDATE}' }
    ],
    [{ sequence_name: 'demo_seq', privileges: '{NULL}' }]
  );

  const { results, exitCode } = await runPostMigrationVerification(mockQuery);

  assert.equal(exitCode, 1);
  assert.equal(results.shyaam_app_table_privileges.status, 'FAIL');
  assert.deepEqual(results.shyaam_app_table_privileges.detail.tables_needing_grants, [
    {
      table: 'audit_events',
      required: ['SELECT', 'INSERT'],
      has: ['SELECT'],
      missing: ['INSERT']
    },
    {
      table: 'documents',
      required: ['SELECT', 'INSERT', 'DELETE'],
      has: ['INSERT', 'SELECT'],
      missing: ['DELETE']
    },
    {
      table: 'request_contact_preferences',
      required: ['SELECT', 'INSERT', 'UPDATE'],
      has: [],
      missing: ['SELECT', 'INSERT', 'UPDATE']
    }
  ]);
  assert.equal(results.shyaam_app_sequence_privileges.status, 'FAIL');
  assert.deepEqual(results.required_grant_sql.detail.statements, [
    'GRANT INSERT ON TABLE public.audit_events TO shyaam_app;',
    'GRANT DELETE ON TABLE public.documents TO shyaam_app;',
    'GRANT SELECT, INSERT, UPDATE ON TABLE public.request_contact_preferences TO shyaam_app;',
    'GRANT USAGE ON SEQUENCE public.demo_seq TO shyaam_app;'
  ]);
});
