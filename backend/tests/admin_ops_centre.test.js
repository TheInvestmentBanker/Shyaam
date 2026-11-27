import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import express from 'express';
import { fileURLToPath } from 'node:url';

import { pool } from '../src/db/pool.js';
import { errorHandler } from '../src/middleware/errorHandler.js';
import adminRouter from '../src/routes/v1/admin.js';
import { signAccessToken } from '../src/middleware/auth.js';
import { resetAdminRoleColumnCacheForTest } from '../src/services/configService.js';

import {
  ADMIN_PERMISSIONS,
  ADMIN_ROLES,
  canAccessDocumentAsAdmin,
  canModifyUserSafetyStatus,
  hasAdminPermission,
  resolveAdminRole
} from '../src/utils/adminRbac.js';
import { formatUserSelf } from '../src/utils/mappers.js';
import { evaluateDocumentAccess } from '../src/routes/v1/requests.js';
import { requireAdminPermission, requireAdminRole } from '../src/middleware/auth.js';
import { getCloudinaryStorageSummary } from '../src/services/storageService.js';
import { ADS_NUMERIC_LIMITS, DEFAULT_ADS_CONFIG } from '../src/services/configService.js';
import {
  clearRuntimeTelemetryForTest,
  getRuntimeTelemetry,
  recordRuntimeError
} from '../src/services/opsTelemetryService.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const migration006Path = path.resolve(__dirname, '../migrations/006_admin_ops_centre.sql');

test('resolveAdminRole preserves legacy Super Admin accounts and validates granular roles', () => {
  assert.deepEqual(ADMIN_ROLES, ['SUPER_ADMIN', 'MODERATOR', 'OPERATIONS', 'DEVELOPER']);
  assert.equal(resolveAdminRole({ isAdmin: false, adminRole: 'SUPER_ADMIN' }), null);
  assert.equal(resolveAdminRole({ isAdmin: true, adminRole: null }), 'SUPER_ADMIN');
  assert.equal(resolveAdminRole({ isAdmin: true, adminRole: 'MODERATOR' }), 'MODERATOR');
  assert.equal(resolveAdminRole({ isAdmin: true, adminRole: 'operations' }), 'OPERATIONS');
  assert.equal(resolveAdminRole({ isAdmin: true, adminRole: 'DEVELOPER' }), 'DEVELOPER');
  assert.equal(resolveAdminRole({ isAdmin: true, fallbackRole: 'MODERATOR' }), 'MODERATOR');
});

test('formatUserSelf includes adminRole cleanly for admins and null for regular users', () => {
  const admin = formatUserSelf({
    id: 'u-1',
    email: 'founder@shyaam.org',
    mobile_number: '+919999999999',
    full_name: 'Founder',
    display_name: 'Founder',
    city: 'Delhi',
    state: 'Delhi',
    public_visibility: 'FIRST_NAME_ONLY',
    recognition_preference: 'PUBLIC_DISPLAY_NAME',
    is_admin: true,
    email_verified: true,
    account_status: 'ACTIVE',
    created_at: '2026-11-01T00:00:00Z'
  });
  assert.equal(admin.isAdmin, true);
  assert.equal(admin.adminRole, 'SUPER_ADMIN');

  const moderator = formatUserSelf(
    {
      id: 'u-2',
      email: 'mod@shyaam.org',
      mobile_number: '+918888888888',
      full_name: 'Moderator',
      display_name: 'Mod',
      city: 'Pune',
      state: 'Maharashtra',
      public_visibility: 'FIRST_NAME_ONLY',
      recognition_preference: 'PUBLIC_DISPLAY_NAME',
      is_admin: true,
      email_verified: true,
      account_status: 'ACTIVE',
      created_at: '2026-11-01T00:00:00Z'
    },
    'MODERATOR'
  );
  assert.equal(moderator.adminRole, 'MODERATOR');

  const donor = formatUserSelf({
    id: 'u-3',
    email: 'donor@shyaam.org',
    mobile_number: '+917777777777',
    full_name: 'Donor',
    display_name: 'Donor',
    city: 'Jaipur',
    state: 'Rajasthan',
    public_visibility: 'FIRST_NAME_ONLY',
    recognition_preference: 'PUBLIC_DISPLAY_NAME',
    is_admin: false,
    email_verified: true,
    account_status: 'ACTIVE',
    created_at: '2026-11-01T00:00:00Z'
  });
  assert.equal(donor.adminRole, null);
});

test('Server-side RBAC enforces least privilege across admin roles', () => {
  // SUPER_ADMIN can manage roles & delete accounts
  assert.equal(hasAdminPermission('SUPER_ADMIN', ADMIN_PERMISSIONS.MANAGE_ADMIN_ROLES), true);
  assert.equal(hasAdminPermission('SUPER_ADMIN', ADMIN_PERMISSIONS.DELETE_USERS), true);

  // MODERATOR can moderate and view bill docs, cannot edit ads or manage roles or delete users
  assert.equal(hasAdminPermission('MODERATOR', ADMIN_PERMISSIONS.MODERATE_REQUESTS), true);
  assert.equal(hasAdminPermission('MODERATOR', ADMIN_PERMISSIONS.INSPECT_BILL_DOCUMENTS), true);
  assert.equal(hasAdminPermission('MODERATOR', ADMIN_PERMISSIONS.EDIT_ADS), false);
  assert.equal(hasAdminPermission('MODERATOR', ADMIN_PERMISSIONS.MANAGE_ADMIN_ROLES), false);
  assert.equal(hasAdminPermission('MODERATOR', ADMIN_PERMISSIONS.DELETE_USERS), false);

  // OPERATIONS can manage ads & infrastructure thresholds, cannot delete users or edit admin roles
  assert.equal(hasAdminPermission('OPERATIONS', ADMIN_PERMISSIONS.EDIT_ADS), true);
  assert.equal(hasAdminPermission('OPERATIONS', ADMIN_PERMISSIONS.EDIT_THRESHOLDS), true);
  assert.equal(hasAdminPermission('OPERATIONS', ADMIN_PERMISSIONS.DELETE_USERS), false);
  assert.equal(hasAdminPermission('OPERATIONS', ADMIN_PERMISSIONS.MANAGE_ADMIN_ROLES), false);

  // DEVELOPER has read-only diagnostics/overview/ads/audit access, no moderation/doc PII/writes
  assert.equal(hasAdminPermission('DEVELOPER', ADMIN_PERMISSIONS.VIEW_INFRASTRUCTURE), true);
  assert.equal(hasAdminPermission('DEVELOPER', ADMIN_PERMISSIONS.VIEW_ADS), true);
  assert.equal(hasAdminPermission('DEVELOPER', ADMIN_PERMISSIONS.EDIT_ADS), false);
  assert.equal(hasAdminPermission('DEVELOPER', ADMIN_PERMISSIONS.MODERATE_REQUESTS), false);
  assert.equal(hasAdminPermission('DEVELOPER', ADMIN_PERMISSIONS.INSPECT_BILL_DOCUMENTS), false);
});

test('Non-SUPER_ADMIN cannot modify SUPER_ADMIN account status and DEVELOPER cannot read private bill documents', () => {
  assert.equal(
    canModifyUserSafetyStatus({
      actorRole: 'MODERATOR',
      targetIsAdmin: true,
      targetAdminRole: 'SUPER_ADMIN'
    }),
    false
  );
  assert.equal(
    canModifyUserSafetyStatus({
      actorRole: 'SUPER_ADMIN',
      targetIsAdmin: true,
      targetAdminRole: 'MODERATOR'
    }),
    true
  );

  const reqRow = {
    id: 'req-1',
    beneficiary_id: 'ben-1',
    moderation_status: 'PENDING_REVIEW',
    assistance_status: 'UNDER_REVIEW',
    helper_bill_visibility: false,
    beneficiary_account_status: 'ACTIVE'
  };

  assert.equal(
    evaluateDocumentAccess({
      requestRow: reqRow,
      user: { id: 'dev-1', is_admin: true, adminRole: 'DEVELOPER' }
    }).allowed,
    false
  );
  assert.equal(
    evaluateDocumentAccess({
      requestRow: reqRow,
      user: { id: 'mod-1', is_admin: true, adminRole: 'MODERATOR' }
    }).allowed,
    true
  );
  assert.equal(canAccessDocumentAsAdmin({ is_admin: true, adminRole: 'OPERATIONS' }), true);
  assert.equal(canAccessDocumentAsAdmin({ is_admin: true, adminRole: 'DEVELOPER' }), false);
});

test('Express middleware requireAdminPermission and requireAdminRole reject unauthorized roles with 403', () => {
  const gate = requireAdminPermission(ADMIN_PERMISSIONS.EDIT_ADS);
  let capturedErr = null;
  gate(
    { user: { id: 'mod-1', is_admin: true, adminRole: 'MODERATOR' } },
    {},
    (err) => {
      capturedErr = err;
    }
  );
  assert.equal(capturedErr.statusCode, 403);
  assert.equal(capturedErr.code, 'ADMIN_FORBIDDEN');

  let passedErr = 'not-called';
  gate(
    { user: { id: 'ops-1', is_admin: true, adminRole: 'OPERATIONS' } },
    {},
    (err) => {
      passedErr = err;
    }
  );
  assert.equal(passedErr, undefined);

  const roleGate = requireAdminRole('SUPER_ADMIN');
  let roleErr = null;
  roleGate(
    { user: { id: 'ops-1', is_admin: true, adminRole: 'OPERATIONS' } },
    {},
    (err) => {
      roleErr = err;
    }
  );
  assert.equal(roleErr.statusCode, 403);
});

test('getCloudinaryStorageSummary fails gracefully when unconfigured or permission-limited and hides secrets', async () => {
  const unconfigured = await getCloudinaryStorageSummary({
    config: {
      uploadsEnabled: false,
      storageMode: 'disabled',
      cloudinary: {
        cloudName: '',
        apiKey: '',
        apiSecret: '',
        uploadPreset: 'shyaam_bills_signed',
        folder: 'shyaam/bills'
      }
    }
  });
  assert.equal(unconfigured.credentialsConfigured, false);
  assert.equal(unconfigured.providerUsageAvailable, false);
  assert.match(unconfigured.limitationReason, /not configured/i);
  assert.equal('apiSecret' in unconfigured, false);
  assert.equal('apiKey' in unconfigured, false);

  const restricted = await getCloudinaryStorageSummary({
    config: {
      uploadsEnabled: true,
      storageMode: 'cloudinary',
      cloudinary: {
        cloudName: 'shyaam-cloud',
        apiKey: 'key',
        apiSecret: 'secret',
        uploadPreset: 'shyaam_bills_signed',
        folder: 'shyaam/bills'
      }
    },
    cloudinaryClient: {
      api: {
        async usage() {
          throw { error: { http_code: 403 } };
        }
      }
    }
  });
  assert.equal(restricted.credentialsConfigured, true);
  assert.equal(restricted.providerUsageAvailable, false);
  assert.match(restricted.limitationReason, /do not permit/i);

  const healthy = await getCloudinaryStorageSummary({
    config: {
      uploadsEnabled: true,
      storageMode: 'cloudinary',
      cloudinary: {
        cloudName: 'shyaam-cloud',
        apiKey: 'key',
        apiSecret: 'secret',
        uploadPreset: 'shyaam_bills_signed',
        folder: 'shyaam/bills'
      }
    },
    cloudinaryClient: {
      api: {
        async usage() {
          return {
            plan: 'Free',
            storage: { usage: 1024000, limit: 26843545600 },
            bandwidth: { usage: 2048000, limit: 26843545600 },
            objects: { usage: 12, limit: 50000 }
          };
        }
      }
    }
  });
  assert.equal(healthy.providerUsageAvailable, true);
  assert.equal(healthy.providerUsage.plan, 'Free');
  assert.equal(healthy.providerUsage.storageUsedBytes, 1024000);
});

test('Runtime error telemetry strips query params and Ads config defaults align with Android RemoteAdConfig', () => {
  clearRuntimeTelemetryForTest();
  recordRuntimeError({
    method: 'GET',
    path: '/v1/requests/123?token=secretValue',
    statusCode: 500,
    code: 'INTERNAL_SERVER_ERROR',
    message: 'Simulated error'
  });
  const snap = getRuntimeTelemetry();
  assert.equal(snap.recentErrorCount, 1);
  assert.equal(snap.recentErrors[0].path, '/v1/requests/123');
  assert.equal(Object.keys(DEFAULT_ADS_CONFIG).length, 12);
  assert.equal(ADS_NUMERIC_LIMITS.interstitialCooldownSeconds.min, 60);
});

test('Migration 006 safely extends users with admin_role and documents rollback', () => {
  const sql = fs.readFileSync(migration006Path, 'utf8');
  assert.match(sql, /ADD COLUMN IF NOT EXISTS admin_role/i);
  assert.match(sql, /SUPER_ADMIN/i);
  assert.match(sql, /MODERATOR/i);
  assert.match(sql, /OPERATIONS/i);
  assert.match(sql, /DEVELOPER/i);
  assert.match(sql, /ops_thresholds/i);
  assert.match(sql, /ROLLBACK GUIDANCE/i);
});

async function withMockedAdminServer(queryHandler, fn) {
  const originalQuery = pool.query.bind(pool);
  pool.query = async (text, params) => queryHandler(text, params);
  resetAdminRoleColumnCacheForTest();

  const app = express();
  app.use(express.json());
  app.use('/v1/admin', adminRouter);
  app.use(errorHandler);

  const server = http.createServer(app);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const { port } = server.address();
  const baseUrl = `http://127.0.0.1:${port}`;
  try {
    return await fn(baseUrl);
  } finally {
    pool.query = originalQuery;
    resetAdminRoleColumnCacheForTest();
    await new Promise((resolve) => server.close(resolve));
  }
}

test('GET /v1/admin/infrastructure enforces RBAC and degrades gracefully on pre-004 schema or restricted DB size', async () => {
  const opsToken = signAccessToken({ id: 'ops-1', is_admin: true, adminRole: 'OPERATIONS' });
  const modToken = signAccessToken({ id: 'mod-1', is_admin: true, adminRole: 'MODERATOR' });

  await withMockedAdminServer(
    async (sql, params) => {
      if (sql.includes('FROM users') && sql.includes('WHERE id = $1')) {
        const uid = params?.[0];
        return {
          rows: [
            {
              id: uid,
              email: `${uid}@shyaam.org`,
              mobile_number: '+919999999999',
              full_name: uid,
              display_name: uid,
              city: 'Delhi',
              state: 'Delhi',
              public_visibility: 'FIRST_NAME_ONLY',
              recognition_preference: 'PUBLIC_DISPLAY_NAME',
              is_admin: true,
              email_verified: true,
              account_status: 'ACTIVE',
              created_at: '2026-11-01T00:00:00Z'
            }
          ]
        };
      }
      if (sql.includes('information_schema.columns')) {
        return { rows: [] };
      }
      if (sql.includes("key = 'admin_roles'")) {
        return {
          rows: [
            {
              value: {
                'ops-1': 'OPERATIONS',
                'mod-1': 'MODERATOR'
              }
            }
          ]
        };
      }
      if (sql.trim() === 'SELECT 1') {
        return { rows: [{ '?column?': 1 }] };
      }
      if (sql.includes('assistance_requests) AS requests')) {
        return {
          rows: [
            {
              users: 12,
              requests: 5,
              documents: 0,
              consents: 2,
              reports: 1,
              audits: 40
            }
          ]
        };
      }
      if (sql.includes('FROM schema_migrations')) {
        return {
          rows: [{ version: '001_initial_schema.sql', applied_at: '2026-11-01T00:00:00Z' }]
        };
      }
      if (sql.includes('pg_database_size')) {
        throw new Error('permission denied for pg_database_size');
      }
      if (sql.includes('pdf_page_count')) {
        const err = new Error('column "pdf_page_count" does not exist');
        err.code = '42703';
        throw err;
      }
      if (sql.includes('FROM documents')) {
        return {
          rows: [
            {
              total_files: 0,
              image_files: 0,
              pdf_files: 0,
              total_bytes: 0,
              uploads_last_24h: 0,
              cloudinary_files: 0,
              local_private_files: 0,
              oracle_s3_files: 0
            }
          ]
        };
      }
      if (sql.includes('UPLOAD_FAILED')) {
        return { rows: [{ failed_count: 0 }] };
      }
      if (sql.includes("key = 'ops_thresholds'")) {
        return { rows: [] };
      }
      return { rows: [] };
    },
    async (baseUrl) => {
      const unauth = await fetch(`${baseUrl}/v1/admin/infrastructure`);
      assert.equal(unauth.status, 401);

      const forbidden = await fetch(`${baseUrl}/v1/admin/infrastructure`, {
        headers: { Authorization: `Bearer ${modToken}` }
      });
      assert.equal(forbidden.status, 403);

      const okRes = await fetch(`${baseUrl}/v1/admin/infrastructure`, {
        headers: { Authorization: `Bearer ${opsToken}` }
      });
      assert.equal(okRes.status, 200);
      const body = await okRes.json();

      assert.equal(body.endpointSupported, true);
      assert.equal(body.backend.status, 'ok');
      assert.equal(body.backend.version, '1.0.0');
      assert.equal(body.database.connected, true);
      assert.equal(body.database.sizeAvailable, false);
      assert.equal(body.database.sizeBytes, null);
      assert.equal(body.database.migrationsAvailable, true);
      assert.equal(body.database.appliedMigrations.length, 1);
      assert.ok(body.database.pendingMigrationFiles.includes('006_admin_ops_centre.sql'));
      assert.equal(body.storage.appMetricsAvailable, true);
      assert.equal(body.storage.pdfPageMetricsAvailable, false);
      assert.equal(body.storage.appMetrics.totalFiles, 0);
      assert.equal(body.storage.appMetrics.totalPdfPages, null);
      assert.equal(body.storage.providerSummary.providerUsageAvailable, false);
      assert.equal(body.storage.providerSummary.uploadsEnabled, false);
      assert.equal(body.thresholds.pendingModerationWarning, 15);
    }
  );
});
