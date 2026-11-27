import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

import { buildEnvConfig } from '../src/config/env.js';
import {
  buildPoolConfig,
  isNeonPooledUrl,
  sanitizeConnectionString,
  shouldUseSsl,
  withTransaction
} from '../src/db/pool.js';
import { resolveMigrationConnectionConfig } from '../src/db/migrate.js';
import { assertUploadsEnabled, validateDocumentUpload } from '../src/services/storageService.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const srcDir = path.resolve(__dirname, '../src');

const STRONG_ACCESS_SECRET = 'a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90';
const STRONG_REFRESH_SECRET = '9f8e7d6c5b4a39281706f5e4d3c2b1a09f8e7d6c5b4a39281706f5e4d3c2b1a0';
const NEON_POOLED_URL =
  'postgresql://shyaam_app:TestPass123@ep-shyaam-primary-pooler.ap-southeast-1.aws.neon.tech/neondb?sslmode=require&channel_binding=require';
const NEON_DIRECT_URL =
  'postgresql://neondb_owner:OwnerPass123@ep-shyaam-primary.ap-southeast-1.aws.neon.tech/neondb?sslmode=require';

test('Production config fails closed when DATABASE_URL or JWT secrets are missing, placeholder, weak, or identical', () => {
  // Completely missing required production variables (previously failed open!)
  assert.throws(
    () => buildEnvConfig({ NODE_ENV: 'production' }),
    /DATABASE_URL[\s\S]*JWT_ACCESS_SECRET[\s\S]*JWT_REFRESH_SECRET/
  );

  // Explicit dev fallback values rejected in production
  assert.throws(
    () =>
      buildEnvConfig({
        NODE_ENV: 'production',
        DATABASE_URL: 'postgresql://localhost:5432/shyaam_dev',
        JWT_ACCESS_SECRET: 'dev-only-access-secret-not-for-prod',
        JWT_REFRESH_SECRET: 'dev-only-refresh-secret-not-for-prod'
      }),
    /DATABASE_URL[\s\S]*JWT_ACCESS_SECRET[\s\S]*JWT_REFRESH_SECRET/
  );

  // Weak / short JWT secrets rejected
  assert.throws(
    () =>
      buildEnvConfig({
        NODE_ENV: 'production',
        DATABASE_URL: NEON_POOLED_URL,
        JWT_ACCESS_SECRET: 'too-short-secret',
        JWT_REFRESH_SECRET: 'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa'
      }),
    /JWT_ACCESS_SECRET[\s\S]*JWT_REFRESH_SECRET/
  );

  // Identical JWT access and refresh secrets rejected
  assert.throws(
    () =>
      buildEnvConfig({
        NODE_ENV: 'production',
        DATABASE_URL: NEON_POOLED_URL,
        JWT_ACCESS_SECRET: STRONG_ACCESS_SECRET,
        JWT_REFRESH_SECRET: STRONG_ACCESS_SECRET
      }),
    /must be different/
  );
});

test('Production Neon + Render config validates cleanly with safe defaults', () => {
  const cfg = buildEnvConfig({
    NODE_ENV: 'production',
    RENDER: 'true',
    DATABASE_URL: NEON_POOLED_URL,
    DB_SSL: 'true',
    DB_POOL_MAX: '5',
    JWT_ACCESS_SECRET: STRONG_ACCESS_SECRET,
    JWT_REFRESH_SECRET: STRONG_REFRESH_SECRET
  });

  assert.equal(cfg.isProd, true);
  assert.equal(cfg.isRender, true);
  assert.equal(cfg.host, '0.0.0.0');
  assert.equal(cfg.dbSsl, true);
  assert.equal(cfg.dbPoolMax, 5);
  assert.equal(cfg.dbConnectionTimeoutMs, 15000);
  assert.equal(cfg.uploadsEnabled, false);
  assert.equal(cfg.storageMode, 'disabled');
});

test('Local development config preserves sensible defaults without requiring production secrets', () => {
  const cfg = buildEnvConfig({ NODE_ENV: 'development' });
  assert.equal(cfg.isProd, false);
  assert.equal(cfg.host, '127.0.0.1');
  assert.equal(cfg.databaseUrl, 'postgresql://localhost:5432/shyaam_dev');
  assert.equal(cfg.dbPoolMax, 5);
  assert.equal(cfg.uploadsEnabled, false);
  assert.equal(cfg.storageMode, 'disabled');
});

test('Neon pool configuration enforces TLS, pool sizing, cold-start timeout, and strips channel_binding', () => {
  assert.equal(isNeonPooledUrl(NEON_POOLED_URL), true);
  assert.equal(isNeonPooledUrl(NEON_DIRECT_URL), false);
  assert.equal(shouldUseSsl(NEON_POOLED_URL, undefined), true);

  const sanitized = sanitizeConnectionString(NEON_POOLED_URL);
  assert.equal(sanitized.includes('channel_binding'), false);
  assert.equal(sanitized.includes('sslmode=require'), true);

  const poolCfg = buildPoolConfig({
    connectionString: NEON_POOLED_URL,
    ssl: true,
    max: 5,
    connectionTimeoutMillis: 15000
  });

  assert.equal(poolCfg.max, 5);
  assert.equal(poolCfg.connectionTimeoutMillis, 15000);
  assert.equal(poolCfg.keepAlive, true);
  assert.deepEqual(poolCfg.ssl, { rejectUnauthorized: true });
  assert.equal(poolCfg.connectionString.includes('channel_binding'), false);
});

test('withTransaction commits cleanly, rolls back on error, and discards broken clients without masking root cause', async () => {
  // 1. Happy path
  const calls1 = [];
  const releaseArgs1 = [];
  const fakePoolOk = {
    async connect() {
      return {
        async query(sql) {
          calls1.push(sql);
          return { rows: [] };
        },
        release(destroy) {
          releaseArgs1.push(destroy);
        }
      };
    }
  };
  const val = await withTransaction(async (client) => {
    await client.query('SELECT 1');
    return 42;
  }, fakePoolOk);
  assert.equal(val, 42);
  assert.deepEqual(calls1, ['BEGIN', 'SELECT 1', 'COMMIT']);
  assert.deepEqual(releaseArgs1, [false]);

  // 2. Callback error + healthy ROLLBACK
  const calls2 = [];
  const releaseArgs2 = [];
  const fakePoolRollbackOk = {
    async connect() {
      return {
        async query(sql) {
          calls2.push(sql);
          return { rows: [] };
        },
        release(destroy) {
          releaseArgs2.push(destroy);
        }
      };
    }
  };
  await assert.rejects(
    () =>
      withTransaction(async () => {
        throw new Error('BUSINESS_RULE_FAILURE');
      }, fakePoolRollbackOk),
    /BUSINESS_RULE_FAILURE/
  );
  assert.deepEqual(calls2, ['BEGIN', 'ROLLBACK']);
  assert.deepEqual(releaseArgs2, [false]);

  // 3. Callback error + broken socket during ROLLBACK preserves original error and destroys client
  const releaseArgs3 = [];
  const fakePoolBrokenSocket = {
    async connect() {
      return {
        async query(sql) {
          if (sql === 'ROLLBACK') {
            throw new Error('Connection terminated unexpectedly');
          }
          return { rows: [] };
        },
        release(destroy) {
          releaseArgs3.push(destroy);
        }
      };
    }
  };
  await assert.rejects(
    () =>
      withTransaction(async () => {
        throw new Error('ORIGINAL_QUERY_TIMEOUT');
      }, fakePoolBrokenSocket),
    /ORIGINAL_QUERY_TIMEOUT/
  );
  assert.deepEqual(releaseArgs3, [true]);
});

test('Migration configuration prefers DIRECT_DATABASE_URL, blocks Neon pooled endpoints, and never auto-runs on server startup', () => {
  const cfgWithDirect = buildEnvConfig({
    NODE_ENV: 'production',
    DATABASE_URL: NEON_POOLED_URL,
    DIRECT_DATABASE_URL: NEON_DIRECT_URL,
    DB_SSL: 'true',
    JWT_ACCESS_SECRET: STRONG_ACCESS_SECRET,
    JWT_REFRESH_SECRET: STRONG_REFRESH_SECRET
  });
  const migCfg = resolveMigrationConnectionConfig(cfgWithDirect);
  assert.equal(migCfg.source, 'DIRECT_DATABASE_URL');
  assert.equal(migCfg.connectionString, NEON_DIRECT_URL);
  assert.equal(migCfg.max, 1);
  assert.equal(migCfg.ssl, true);

  // Rejects running migrations over a Neon -pooler endpoint when DIRECT_DATABASE_URL is omitted
  const cfgPooledOnly = buildEnvConfig({
    NODE_ENV: 'production',
    DATABASE_URL: NEON_POOLED_URL,
    DB_SSL: 'true',
    JWT_ACCESS_SECRET: STRONG_ACCESS_SECRET,
    JWT_REFRESH_SECRET: STRONG_REFRESH_SECRET
  });
  assert.throws(
    () => resolveMigrationConnectionConfig(cfgPooledOnly),
    /pooled \(-pooler\)|DIRECT_DATABASE_URL/
  );

  // Confirm server.js and app.js never import or trigger migrations on startup
  const serverSrc = fs.readFileSync(path.join(srcDir, 'server.js'), 'utf8');
  const appSrc = fs.readFileSync(path.join(srcDir, 'app.js'), 'utf8');
  assert.equal(serverSrc.includes('migrate'), false);
  assert.equal(appSrc.includes('migrate'), false);
});

test('Upload safety blocks real uploads by default, blocks local_private on Render, validates Cloudinary fail-closed, and preserves image validation', () => {
  // Disabled by default
  const defaultProdCfg = buildEnvConfig({
    NODE_ENV: 'production',
    RENDER: 'true',
    DATABASE_URL: NEON_POOLED_URL,
    DB_SSL: 'true',
    JWT_ACCESS_SECRET: STRONG_ACCESS_SECRET,
    JWT_REFRESH_SECRET: STRONG_REFRESH_SECRET
  });
  assert.throws(() => assertUploadsEnabled(defaultProdCfg), /currently disabled|UPLOADS_DISABLED/);

  // local_private blocked on Render even if UPLOADS_ENABLED=true
  assert.throws(
    () =>
      buildEnvConfig({
        NODE_ENV: 'production',
        RENDER: 'true',
        DATABASE_URL: NEON_POOLED_URL,
        DB_SSL: 'true',
        JWT_ACCESS_SECRET: STRONG_ACCESS_SECRET,
        JWT_REFRESH_SECRET: STRONG_REFRESH_SECRET,
        UPLOADS_ENABLED: 'true',
        STORAGE_MODE: 'local_private'
      }),
    /ephemeral|prohibited on Render/
  );

  // oracle_s3 blocked without complete approved credentials
  assert.throws(
    () =>
      buildEnvConfig({
        NODE_ENV: 'production',
        RENDER: 'true',
        DATABASE_URL: NEON_POOLED_URL,
        DB_SSL: 'true',
        JWT_ACCESS_SECRET: STRONG_ACCESS_SECRET,
        JWT_REFRESH_SECRET: STRONG_REFRESH_SECRET,
        UPLOADS_ENABLED: 'true',
        STORAGE_MODE: 'oracle_s3'
      }),
    /oracle_s3 requires approved object storage credentials/
  );

  // cloudinary blocked when UPLOADS_ENABLED=true without credentials
  assert.throws(
    () =>
      buildEnvConfig({
        NODE_ENV: 'production',
        RENDER: 'true',
        DATABASE_URL: NEON_POOLED_URL,
        DB_SSL: 'true',
        JWT_ACCESS_SECRET: STRONG_ACCESS_SECRET,
        JWT_REFRESH_SECRET: STRONG_REFRESH_SECRET,
        UPLOADS_ENABLED: 'true',
        STORAGE_MODE: 'cloudinary'
      }),
    /STORAGE_MODE=cloudinary requires Cloudinary credentials/
  );

  // Unsupported storage providers rejected
  assert.throws(
    () =>
      buildEnvConfig({
        NODE_ENV: 'development',
        STORAGE_MODE: 'unsupported_provider'
      }),
    /Unsupported STORAGE_MODE/
  );

  // Existing magic-byte image validation remains fully intact
  const jpegBuf = Buffer.from([
    0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46, 0x49, 0x46, 0x00, 0x01, 0x01, 0x00, 0x00, 0x01
  ]);
  assert.equal(validateDocumentUpload(jpegBuf, 'bill.jpg').mimeType, 'image/jpeg');
});

test('Rate limiter preserves IP/account protection and Express app startup emits zero ERR_ERL warnings', async () => {
  const { execFileSync } = await import('node:child_process');
  const {
    buildAccountKey,
    generalApiLimiter,
    authRateLimiter,
    requestSubmitIpLimiter,
    requestSubmitAccountLimiter,
    uploadRateLimiter,
    uploadAccountLimiter,
    ssvRateLimiter
  } = await import('../src/middleware/rateLimiter.js');

  assert.equal(buildAccountKey({ user: { id: 'user-123' }, ip: '203.0.113.10' }), 'user:user-123');
  assert.equal(buildAccountKey({ ip: '203.0.113.10' }), 'ip:203.0.113.10');
  assert.equal(buildAccountKey({}), 'ip:unknown');

  for (const limiter of [
    generalApiLimiter,
    authRateLimiter,
    requestSubmitIpLimiter,
    requestSubmitAccountLimiter,
    uploadRateLimiter,
    uploadAccountLimiter,
    ssvRateLimiter
  ]) {
    assert.equal(typeof limiter, 'function');
  }

  // Fresh subprocess import of app.js + createApp() must emit zero ValidationError / ERR_ERL_* warnings
  const backendRoot = path.resolve(__dirname, '..');
  const combinedOutput = execFileSync(
    process.execPath,
    [
      '-e',
      "import('./src/app.js').then(({ createApp }) => { const app = createApp(); if (typeof app !== 'function') process.exit(2); process.stdout.write('APP_READY'); process.exit(0); })"
    ],
    {
      cwd: backendRoot,
      encoding: 'utf8',
      stdio: ['ignore', 'pipe', 'pipe']
    }
  );
  assert.equal(combinedOutput, 'APP_READY');

  // Also capture stderr explicitly via spawnSync to guarantee zero warnings on stderr
  const { spawnSync } = await import('node:child_process');
  const proc = spawnSync(
    process.execPath,
    [
      '-e',
      "import('./src/app.js').then(({ createApp }) => { createApp(); process.exit(0); })"
    ],
    { cwd: backendRoot, encoding: 'utf8' }
  );
  assert.equal(proc.status, 0);
  assert.equal(proc.stderr.includes('ERR_ERL'), false, `Unexpected stderr: ${proc.stderr}`);
  assert.equal(proc.stderr.includes('ValidationError'), false, `Unexpected stderr: ${proc.stderr}`);
});

