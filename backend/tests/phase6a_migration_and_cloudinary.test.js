import test from 'node:test';
import assert from 'node:assert/strict';
import { PDFDocument } from 'pdf-lib';

import { buildEnvConfig } from '../src/config/env.js';
import {
  defaultMigrationsDir,
  getMigrationStatusAndPreflight,
  runMigrations,
  validateMigrationSequence,
  verifyAllMigrationsValid
} from '../src/db/migrate.js';
import {
  evaluateCloudinaryWarningPolicy,
  getCloudinaryStorageSummary,
  INTERNAL_STORAGE_WARNING_PERCENT,
  readPrivateDocument,
  storePrivateDocument
} from '../src/services/storageService.js';

const DIRECT_URL = 'postgresql://neondb_owner:Pass123@ep-demo.ap-southeast-1.aws.neon.tech/neondb?sslmode=require';
const POOLED_URL = 'postgresql://shyaam_app:Pass123@ep-demo-pooler.ap-southeast-1.aws.neon.tech/neondb?sslmode=require';

test('Phase 6A: validateMigrationSequence enforces strict 001..N contiguous numbering and verifyAllMigrationsValid validates 001-006 cleanly', async () => {
  assert.deepEqual(
    validateMigrationSequence(['002_b.sql', '001_a.sql', '003_c.sql']),
    ['001_a.sql', '002_b.sql', '003_c.sql']
  );

  assert.throws(
    () => validateMigrationSequence(['001_a.sql', '003_c.sql']),
    /gap detected/i
  );
  assert.throws(
    () => validateMigrationSequence(['001_a.sql', '001_b.sql']),
    /Duplicate migration sequence prefix/i
  );
  assert.throws(
    () => validateMigrationSequence(['bad_name.sql']),
    /Invalid migration filename/i
  );

  const manifest = await verifyAllMigrationsValid(defaultMigrationsDir);
  assert.deepEqual(
    manifest.map((m) => m.version),
    [
      '001_initial_schema.sql',
      '002_moderation_and_multi_images.sql',
      '003_contact_preferences_and_consent.sql',
      '004_cloudinary_and_pdf_attachments.sql',
      '005_helper_bill_visibility.sql',
      '006_admin_ops_centre.sql'
    ]
  );
  // Migrations 003-006 must all include explicit manual rollback guidance
  for (const item of manifest.slice(2)) {
    assert.equal(item.hasRollbackGuidance, true, `${item.version} missing ROLLBACK GUIDANCE`);
  }
});

test('Phase 6A: sequential migration runner applies ONLY pending 003-006 in order with advisory lock & transaction rollback safety', async () => {
  const executedSql = [];
  const appliedVersions = new Set(['001_initial_schema.sql', '002_moderation_and_multi_images.sql']);
  let unlocked = false;
  let endCalled = false;

  const mockPoolFactory = () => ({
    async query(sql, params = []) {
      const s = String(sql);
      if (s.includes('SELECT EXISTS') && s.includes('schema_migrations')) {
        return { rows: [{ present: true }] };
      }
      if (s.includes('FROM schema_migrations')) {
        return { rows: [...appliedVersions].map((v) => ({ version: v, applied_at: new Date().toISOString() })) };
      }
      if (s.includes('pg_advisory_unlock')) {
        unlocked = true;
      }
      if (s.includes('version() AS pg_version')) {
        return { rows: [{ pg_version: 'PostgreSQL 18.0', db_name: 'neondb', db_user: 'neondb_owner' }] };
      }
      if (s.includes('pre_pdf_docs_count')) {
        return {
          rows: [
            {
              users_count: 10,
              documents_count: 2,
              requests_count: 4,
              contact_requests_count: 1,
              contact_consents_count: 1,
              pre_pdf_docs_count: 0
            }
          ]
        };
      }
      return { rows: [] };
    },
    async connect() {
      return {
        async query(sql, params = []) {
          const s = String(sql);
          if (s === 'BEGIN' || s === 'COMMIT' || s === 'ROLLBACK') return { rows: [] };
          if (s.includes('INSERT INTO schema_migrations')) {
            appliedVersions.add(params[0]);
            executedSql.push(`TRACK:${params[0]}`);
            return { rows: [] };
          }
          executedSql.push(s.slice(0, 80));
          return { rows: [] };
        },
        release() {}
      };
    },
    async end() {
      endCalled = true;
    }
  });

  const cfg = buildEnvConfig({
    NODE_ENV: 'production',
    DATABASE_URL: POOLED_URL,
    DIRECT_DATABASE_URL: DIRECT_URL,
    JWT_ACCESS_SECRET: 'a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90',
    JWT_REFRESH_SECRET: '9f8e7d6c5b4a39281706f5e4d3c2b1a09f8e7d6c5b4a39281706f5e4d3c2b1a0'
  });

  // 1. Read-only preflight identifies exact pending 003-006 without writing
  const preflight = await getMigrationStatusAndPreflight(cfg, { poolFactory: mockPoolFactory });
  assert.equal(preflight.connectionSource, 'DIRECT_DATABASE_URL');
  assert.deepEqual(preflight.pending, [
    '003_contact_preferences_and_consent.sql',
    '004_cloudinary_and_pdf_attachments.sql',
    '005_helper_bill_visibility.sql',
    '006_admin_ops_centre.sql'
  ]);
  assert.equal(executedSql.length, 0);

  // 2. Sequential run applies ONLY 003 -> 004 -> 005 -> 006 in strict order
  const result = await runMigrations(cfg, { poolFactory: mockPoolFactory });
  assert.deepEqual(result.newlyApplied, [
    '003_contact_preferences_and_consent.sql',
    '004_cloudinary_and_pdf_attachments.sql',
    '005_helper_bill_visibility.sql',
    '006_admin_ops_centre.sql'
  ]);
  assert.deepEqual(
    executedSql.filter((x) => x.startsWith('TRACK:')),
    [
      'TRACK:003_contact_preferences_and_consent.sql',
      'TRACK:004_cloudinary_and_pdf_attachments.sql',
      'TRACK:005_helper_bill_visibility.sql',
      'TRACK:006_admin_ops_centre.sql'
    ]
  );
  assert.equal(unlocked, true);
  assert.equal(endCalled, true);
});

test('Phase 6A: Cloudinary defaults align to shyaam_bills_signed + folder shyaam, and readPrivateDocument handles 401/403/404 without leaking signed URLs', async () => {
  const cfg = buildEnvConfig({
    NODE_ENV: 'development',
    UPLOADS_ENABLED: 'true',
    STORAGE_MODE: 'cloudinary',
    CLOUDINARY_CLOUD_NAME: 'hkcqdfpx',
    CLOUDINARY_API_KEY: '111111111111111',
    CLOUDINARY_API_SECRET: 'test_secret_value_not_real'
  });
  assert.equal(cfg.cloudinary.cloudName, 'hkcqdfpx');
  assert.equal(cfg.cloudinary.uploadPreset, 'shyaam_bills_signed');
  assert.equal(cfg.cloudinary.folder, 'shyaam');

  const uploads = [];
  const mockCloudinary = {
    uploader: {
      upload_stream(options, cb) {
        uploads.push(options);
        const chunks = [];
        return {
          write: (c) => chunks.push(c),
          end: (b) => {
            if (b) chunks.push(b);
            cb(null, { public_id: options.public_id });
          }
        };
      },
      async destroy() {
        return { result: 'ok' };
      }
    },
    utils: {
      private_download_url(publicId, format, opts) {
        return `https://api.cloudinary.com/v1_1/hkcqdfpx/${opts.resource_type}/download?public_id=${encodeURIComponent(publicId)}&type=${opts.type}&api_key=SECRET_SHOULD_NEVER_LEAK`;
      }
    }
  };

  const doc = await PDFDocument.create();
  doc.addPage([300, 400]);
  const pdfBytes = Buffer.from(await doc.save());
  const storedPdf = await storePrivateDocument({
    ownerId: 'owner-uuid-1',
    buffer: pdfBytes,
    originalFilename: 'bill.pdf',
    config: cfg,
    cloudinaryClient: mockCloudinary
  });
  assert.ok(storedPdf.storageKey.startsWith('shyaam/owner-uuid-1/'));
  assert.equal(uploads[0].upload_preset, 'shyaam_bills_signed');
  assert.equal(uploads[0].type, 'authenticated');
  assert.equal(uploads[0].resource_type, 'raw');

  // Verify 401, 403, and 404 map cleanly without leaking signed URLs
  for (const status of [401, 403]) {
    await assert.rejects(
      () =>
        readPrivateDocument({
          ...storedPdf,
          config: cfg,
          cloudinaryClient: mockCloudinary,
          fetchImpl: async () => new Response('Denied', { status })
        }),
      (err) =>
        err.statusCode === 502 &&
        err.code === 'STORAGE_READ_FAILED' &&
        !err.message.includes('SECRET_SHOULD_NEVER_LEAK')
    );
  }

  await assert.rejects(
    () =>
      readPrivateDocument({
        ...storedPdf,
        config: cfg,
        cloudinaryClient: mockCloudinary,
        fetchImpl: async () => new Response('Missing', { status: 404 })
      }),
    (err) => err.statusCode === 404 && err.code === 'DOCUMENT_FILE_MISSING'
  );
});

test('Phase 6A: Cloudinary usage safeguards distinguish unavailable vs 0 metrics and evaluate 85% as internal warning policy only', async () => {
  const zeroUsage = await getCloudinaryStorageSummary({
    config: {
      uploadsEnabled: true,
      storageMode: 'cloudinary',
      cloudinary: {
        cloudName: 'hkcqdfpx',
        apiKey: '111',
        apiSecret: 'sec',
        uploadPreset: 'shyaam_bills_signed',
        folder: 'shyaam'
      }
    },
    cloudinaryClient: {
      api: {
        async usage() {
          return {
            plan: 'Free',
            storage: { usage: 0, limit: 1000 },
            bandwidth: { usage: 860, limit: 1000 },
            transformations: { usage: 0, limit: 25000 }
          };
        }
      }
    }
  });

  assert.equal(zeroUsage.providerUsage.storageUsedBytes, 0);
  assert.equal(zeroUsage.providerUsage.transformationsUsed, 0);
  assert.equal(zeroUsage.providerUsage.objectsUsed, null);

  const policy = evaluateCloudinaryWarningPolicy({
    providerSummary: zeroUsage,
    appMetrics: { totalFiles: 2200, totalTrackedBytes: 10 * 1024 * 1024 },
    opsThresholds: { storageUsedMbWarning: 2048, storageObjectsWarning: 2500 }
  });
  assert.equal(policy.thresholdPercent, INTERNAL_STORAGE_WARNING_PERCENT);
  assert.equal(policy.isInternalPolicyOnly, true);
  assert.match(policy.policyNote, /not a guaranteed Cloudinary provider quota/i);
  assert.ok(policy.alerts.some((a) => a.metric === 'provider_bandwidth' && a.utilizationPercent === 86));
  assert.ok(policy.alerts.some((a) => a.metric === 'tracked_objects' && a.utilizationPercent === 88));
});
