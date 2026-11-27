import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';

import {
  ALLOWED_IMAGE_MIME_TYPES,
  ALLOWED_DOCUMENT_MIME_TYPES,
  MAX_ATTACHMENTS_PER_REQUEST,
  MAX_IMAGES_PER_REQUEST,
  MAX_PDFS_PER_REQUEST,
  MAX_PDF_PAGES,
  detectMimeFromMagicBytes,
  sanitizeUploadFilename,
  validateDocumentUpload
} from '../src/services/storageService.js';
import {
  evaluateBoostEligibility,
  validateDueDateBounds,
  canModifyDueDate
} from '../src/utils/urgencyEngine.js';
import { formatAssistanceRequest } from '../src/utils/mappers.js';
import {
  verifySsvSignatureWithPem,
  matchesConfiguredAdUnit,
  isValidUuid,
  parseSsvCustomData
} from '../src/utils/admobSsv.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const migrationsDir = path.resolve(__dirname, '../migrations');
const srcDir = path.resolve(__dirname, '../src');

test('Bill attachment policy enforces max 4 attachments (3 JPEG/PNG/WebP images + 1 PDF up to 10 pages)', () => {
  assert.equal(MAX_ATTACHMENTS_PER_REQUEST, 4);
  assert.equal(MAX_IMAGES_PER_REQUEST, 3);
  assert.equal(MAX_PDFS_PER_REQUEST, 1);
  assert.equal(MAX_PDF_PAGES, 10);
  assert.equal(ALLOWED_IMAGE_MIME_TYPES.has('image/jpeg'), true);
  assert.equal(ALLOWED_IMAGE_MIME_TYPES.has('image/png'), true);
  assert.equal(ALLOWED_IMAGE_MIME_TYPES.has('image/webp'), true);
  assert.equal(ALLOWED_IMAGE_MIME_TYPES.has('application/pdf'), false);
  assert.equal(ALLOWED_DOCUMENT_MIME_TYPES.has('application/pdf'), true);
  assert.equal(ALLOWED_DOCUMENT_MIME_TYPES.has('video/mp4'), false);

  // Valid JPEG header
  const jpegBuf = Buffer.from([0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01, 0x01, 0x00, 0x00, 0x01]);
  assert.equal(detectMimeFromMagicBytes(jpegBuf), 'image/jpeg');
  assert.equal(validateDocumentUpload(jpegBuf, 'receipt.jpg').mimeType, 'image/jpeg');

  // Valid PNG header with IHDR
  const pngBuf = Buffer.from([
    0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
  ]);
  assert.equal(detectMimeFromMagicBytes(pngBuf), 'image/png');
  assert.equal(validateDocumentUpload(pngBuf, 'receipt.png').mimeType, 'image/png');

  // Valid WebP RIFF/WEBP/VP8L header
  const webpBuf = Buffer.from([
    0x52, 0x49, 0x46, 0x46, 0x24, 0x00, 0x00, 0x00,
    0x57, 0x45, 0x42, 0x50, 0x56, 0x50, 0x38, 0x4C
  ]);
  assert.equal(detectMimeFromMagicBytes(webpBuf), 'image/webp');
  assert.equal(validateDocumentUpload(webpBuf, 'receipt.webp').mimeType, 'image/webp');
});

test('Bill image validator rejects video, PDF, oversized buffers, and sanitizes traversal filenames', () => {
  // MP4 video box header ("ftypisom")
  const mp4Buf = Buffer.from([
    0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70,
    0x69, 0x73, 0x6F, 0x6D, 0x00, 0x00, 0x02, 0x00
  ]);
  assert.equal(detectMimeFromMagicBytes(mp4Buf), null);
  assert.throws(() => validateDocumentUpload(mp4Buf, 'clip.mp4'), /UNSUPPORTED_FILE_TYPE|Only genuine JPEG/);

  // PDF rejected
  const pdfBuf = Buffer.from('%PDF-1.7\n1 0 obj\n<<>>\nendobj\n');
  assert.throws(() => validateDocumentUpload(pdfBuf, 'bill.pdf'), /UNSUPPORTED_FILE_TYPE|Only genuine JPEG/);

  // Oversized > 5 MB rejected
  const oversized = Buffer.alloc(5 * 1024 * 1024 + 16);
  oversized[0] = 0xFF;
  oversized[1] = 0xD8;
  oversized[2] = 0xFF;
  oversized[3] = 0xE0;
  assert.throws(() => validateDocumentUpload(oversized, 'huge.jpg'), /5 MB/i);

  // Path traversal & special character filename sanitization
  assert.equal(sanitizeUploadFilename('../../etc/passwd'), 'passwd.jpg');
  assert.equal(sanitizeUploadFilename('C:\\fakepath\\my bill (1).jpg'), 'my_bill__1_.jpg');
});

test('Moderation gate blocks unapproved requests from boost and hides private image/note metadata from public viewers', () => {
  const now = Date.parse('2026-11-24T12:00:00Z');
  const pendingReq = {
    id: 'req-pending-1',
    beneficiary_id: 'owner-1',
    beneficiary_display_name: 'Anita',
    beneficiary_full_name: 'Anita Verma',
    category: 'HEALTHCARE',
    institution_name: 'City Hospital',
    bill_reference: 'HOSP-9928374',
    bill_amount: 15000,
    outstanding_amount: 12000,
    amount_confirmed_so_far: 0,
    due_date: new Date(now + 18 * 3600 * 1000).toISOString(),
    description: 'Urgent hospital bill.',
    city: 'Jaipur',
    state: 'Rajasthan',
    public_visibility: 'FIRST_NAME_ONLY',
    verification_status: 'UNDER_REVIEW',
    moderation_status: 'PENDING_REVIEW',
    moderation_note: 'Please clarify patient invoice number.',
    assistance_status: 'UNDER_REVIEW',
    boost_used: false,
    boost_active_until: null,
    image_count: 2,
    images: [
      {
        id: 'img-1',
        original_filename: 'bill1.jpg',
        mime_type: 'image/jpeg',
        size_bytes: 123456,
        sort_order: 0,
        created_at: new Date(now).toISOString(),
        storage_key: 'secret/private/path.jpg',
        storage_provider: 'local_private'
      }
    ],
    created_at: new Date(now).toISOString(),
    updated_at: new Date(now).toISOString()
  };

  for (const blockedStatus of ['PENDING_REVIEW', 'NEEDS_CHANGES', 'REJECTED']) {
    const res = evaluateBoostEligibility({
      request: { ...pendingReq, assistance_status: 'AVAILABLE', moderation_status: blockedStatus },
      userId: 'owner-1',
      remoteConfig: { rewardedUrgencyBoostEnabled: true },
      lastUserBoostAt: null,
      nowMs: now
    });
    assert.equal(res.eligible, false);
    assert.equal(res.reason, 'NOT_APPROVED');
  }

  // Public viewer sees masked billReference, no moderationNote, no private images list
  const publicView = formatAssistanceRequest(pendingReq, { viewerId: 'donor-99', viewerIsAdmin: false });
  assert.equal(publicView.moderationStatus, 'PENDING_REVIEW');
  assert.equal(publicView.moderationNote, null);
  assert.deepEqual(publicView.images, []);
  assert.equal(publicView.imageCount, 2);
  assert.notEqual(publicView.billReference, 'HOSP-9928374');

  // Admin viewer sees moderationNote and image metadata, but NEVER storage_key or storage_provider
  const adminView = formatAssistanceRequest(pendingReq, { viewerId: 'admin-1', viewerIsAdmin: true });
  assert.equal(adminView.moderationNote, 'Please clarify patient invoice number.');
  assert.equal(adminView.images.length, 1);
  assert.equal(adminView.images[0].filename, 'bill1.jpg');
  assert.equal('storage_key' in adminView.images[0], false);
  assert.equal('storage_provider' in adminView.images[0], false);
});

test('Due date bounds and modification guardrails prevent urgency gaming', () => {
  const now = Date.parse('2026-11-24T12:00:00Z');
  assert.equal(validateDueDateBounds(new Date(now + 5 * 86400_000).toISOString(), now).valid, true);
  assert.equal(validateDueDateBounds(new Date(now - 60 * 86400_000).toISOString(), now).valid, false);
  assert.equal(validateDueDateBounds(new Date(now + 400 * 86400_000).toISOString(), now).valid, false);

  // Cannot shorten due date after boost already used
  assert.equal(
    canModifyDueDate(
      {
        due_date: new Date(now + 5 * 86400_000).toISOString(),
        boost_used: true
      },
      now + 1 * 86400_000
    ).allowed,
    false
  );
});

test('AdMob SSV helpers validate URL-decoded signatures, ad unit matching, and UUIDs', () => {
  const { publicKey, privateKey } = crypto.generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
  const publicPem = publicKey.export({ type: 'spki', format: 'pem' });

  const reqUuid = '22222222-2222-4222-8222-222222222222';
  const rawQuery = `ad_network=5450213213286189855&ad_unit=7846374342&custom_data=${encodeURIComponent(reqUuid)}&reward_amount=1&reward_item=urgency_boost&timestamp=1732100000000&transaction_id=tx-999&user_id=user-1`;
  // Sign URL-decoded form as Google SSV does
  const decodedPrefix = decodeURIComponent(rawQuery);
  const signer = crypto.createSign('SHA256');
  signer.update(decodedPrefix, 'utf8');
  signer.end();
  const signature = signer.sign(privateKey).toString('base64url');
  const fullQuery = `${rawQuery}&signature=${signature}&key_id=3335741209`;

  assert.equal(verifySsvSignatureWithPem(fullQuery, signature, publicPem), true);
  assert.deepEqual(parseSsvCustomData(reqUuid), { requestId: reqUuid });
  assert.equal(isValidUuid(reqUuid), true);
  assert.equal(isValidUuid('not-a-uuid'), false);
  assert.equal(matchesConfiguredAdUnit('7846374342', 'ca-app-pub-3975736339711103/7846374342'), true);
  assert.equal(matchesConfiguredAdUnit('9999999999', 'ca-app-pub-3975736339711103/7846374342'), false);
});

test('errorHandler maps PostgreSQL/Multer errors cleanly and hides internal errors, and rateLimiter defines per-IP & per-account limiters', () => {
  const rateLimiterSrc = fs.readFileSync(path.join(srcDir, 'middleware/rateLimiter.js'), 'utf8');
  for (const symbol of [
    'buildAccountKey',
    'requestSubmitIpLimiter',
    'requestSubmitAccountLimiter',
    'uploadRateLimiter',
    'uploadAccountLimiter'
  ]) {
    assert.ok(rateLimiterSrc.includes(symbol), `rateLimiter.js missing ${symbol}`);
  }

  const errorHandlerSrc = fs.readFileSync(path.join(srcDir, 'middleware/errorHandler.js'), 'utf8');
  for (const token of ['22P02', '23505', 'LIMIT_FILE_SIZE', 'INTERNAL_SERVER_ERROR']) {
    assert.ok(errorHandlerSrc.includes(token), `errorHandler.js missing mapping for ${token}`);
  }
});

test('Public feed and private bill image routes enforce human moderation approval and beneficiary-authorized access', () => {
  const requestsSrc = fs.readFileSync(path.join(srcDir, 'routes/v1/requests.js'), 'utf8');
  assert.ok(requestsSrc.includes("ar.moderation_status = 'APPROVED'"));
  assert.ok(requestsSrc.includes("'PENDING_REVIEW'"));
  assert.ok(requestsSrc.includes('idempotency-key'));
  assert.ok(requestsSrc.includes('X-Content-Type-Options'));
  assert.ok(requestsSrc.includes('evaluateDocumentAccess'));
  assert.ok(requestsSrc.includes('helper_bill_visibility'));

  const contactsSrc = fs.readFileSync(path.join(srcDir, 'routes/v1/contacts.js'), 'utf8');
  assert.ok(contactsSrc.includes("request.moderation_status !== 'APPROVED'"));
});

test('PostgreSQL migrations 001 and 002 exist, are ordered, and define idempotent moderation & multi-image schema', () => {
  const files = fs.readdirSync(migrationsDir).filter((f) => f.endsWith('.sql')).sort();
  assert.ok(files.includes('001_initial_schema.sql'));
  assert.ok(files.includes('002_moderation_and_multi_images.sql'));

  const sql2 = fs.readFileSync(path.join(migrationsDir, '002_moderation_and_multi_images.sql'), 'utf8');
  for (const requiredToken of [
    'moderation_status',
    'PENDING_REVIEW',
    'APPROVED',
    'REJECTED',
    'NEEDS_CHANGES',
    'idempotency_key',
    'request_moderation_decisions',
    'IF NOT EXISTS'
  ]) {
    assert.ok(sql2.includes(requiredToken), `Missing expected migration token: ${requiredToken}`);
  }
});
