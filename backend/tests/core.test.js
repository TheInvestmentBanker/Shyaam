import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';

import {
  URGENCY_TIERS,
  classifyUrgencyTier,
  calculateUrgencyRanking,
  evaluateBoostEligibility,
  sortRequestsByAuthoritativeUrgency
} from '../src/utils/urgencyEngine.js';
import { verifySsvSignatureWithPem, parseSsvCustomData } from '../src/utils/admobSsv.js';
import { detectMimeFromMagicBytes, validateDocumentUpload } from '../src/services/storageService.js';
import { hashPassword, verifyPassword } from '../src/utils/password.js';
import { formatAssistanceRequest } from '../src/utils/mappers.js';

const HOUR = 60 * 60 * 1000;

test('classifyUrgencyTier maps deadlines accurately to CRITICAL, URGENT, UPCOMING, NORMAL', () => {
  const now = Date.parse('2026-11-20T12:00:00Z');
  assert.equal(classifyUrgencyTier(new Date(now - 2 * HOUR), now), URGENCY_TIERS.CRITICAL); // overdue
  assert.equal(classifyUrgencyTier(new Date(now + 12 * HOUR), now), URGENCY_TIERS.CRITICAL); // <= 24h
  assert.equal(classifyUrgencyTier(new Date(now + 48 * HOUR), now), URGENCY_TIERS.URGENT);   // <= 72h
  assert.equal(classifyUrgencyTier(new Date(now + 120 * HOUR), now), URGENCY_TIERS.UPCOMING); // <= 7d
  assert.equal(classifyUrgencyTier(new Date(now + 240 * HOUR), now), URGENCY_TIERS.NORMAL); // > 7d
});

test('Urgency ranking ensures verified requests outrank unverified and boost NEVER jumps tiers', () => {
  const now = Date.parse('2026-11-20T12:00:00Z');
  const criticalUnboosted = {
    id: 'crit-1',
    due_date: new Date(now + 20 * HOUR).toISOString(),
    verification_status: 'VERIFIED',
    bill_amount: 5000,
    amount_confirmed_so_far: 0,
    created_at: new Date(now - 2 * HOUR).toISOString(),
    boost_active_until: null
  };
  const urgentBoosted = {
    id: 'urg-boosted',
    due_date: new Date(now + 30 * HOUR).toISOString(),
    verification_status: 'VERIFIED',
    bill_amount: 5000,
    amount_confirmed_so_far: 0,
    created_at: new Date(now - 2 * HOUR).toISOString(),
    boost_active_until: new Date(now + 10 * 60 * 1000).toISOString()
  };
  const urgentUnboosted = {
    id: 'urg-normal',
    due_date: new Date(now + 30 * HOUR).toISOString(),
    verification_status: 'VERIFIED',
    bill_amount: 5000,
    amount_confirmed_so_far: 0,
    created_at: new Date(now - 2 * HOUR).toISOString(),
    boost_active_until: null
  };
  const urgentUnverifiedBoosted = {
    id: 'urg-unverified-boosted',
    due_date: new Date(now + 26 * HOUR).toISOString(),
    verification_status: 'SUBMITTED',
    bill_amount: 5000,
    amount_confirmed_so_far: 0,
    created_at: new Date(now - 2 * HOUR).toISOString(),
    boost_active_until: new Date(now + 10 * 60 * 1000).toISOString()
  };

  const sorted = sortRequestsByAuthoritativeUrgency(
    [urgentUnverifiedBoosted, urgentUnboosted, urgentBoosted, criticalUnboosted],
    now
  );

  // Critical ALWAYS stays above Urgent even when Urgent has an active boost
  assert.equal(sorted[0].id, 'crit-1');
  // Within Verified Urgent, the boosted request rises ahead of unboosted peer
  assert.equal(sorted[1].id, 'urg-boosted');
  assert.equal(sorted[2].id, 'urg-normal');
  // Unverified request NEVER overtakes verified requests in same tier even if boosted
  assert.equal(sorted[3].id, 'urg-unverified-boosted');
});

test('Urgency boost automatically expires after 10 minutes with zero penalty', () => {
  const start = Date.parse('2026-11-20T12:00:00Z');
  const expiresAt = new Date(start + 10 * 60 * 1000);
  const req = {
    due_date: new Date(start + 36 * HOUR).toISOString(),
    verification_status: 'VERIFIED',
    bill_amount: 10000,
    amount_confirmed_so_far: 0,
    created_at: new Date(start - 24 * HOUR).toISOString(),
    boost_active_until: expiresAt.toISOString()
  };

  const duringBoost = calculateUrgencyRanking(req, start + 5 * 60 * 1000);
  const afterBoost = calculateUrgencyRanking(req, start + 11 * 60 * 1000);
  const neverBoosted = calculateUrgencyRanking({ ...req, boost_active_until: null }, start + 11 * 60 * 1000);

  assert.equal(duringBoost.boostActive, true);
  assert.equal(afterBoost.boostActive, false);
  assert.ok(duringBoost.urgencyScore > afterBoost.urgencyScore);
  // Declining or after expiry yields the exact same score (zero penalty)
  assert.equal(afterBoost.urgencyScore, neverBoosted.urgencyScore);
});

test('evaluateBoostEligibility enforces remote flag, urgent tier, single boost, and 240-min cooldown', () => {
  const now = Date.parse('2026-11-20T12:00:00Z');
  const urgentReq = {
    beneficiary_id: 'user-1',
    assistance_status: 'AVAILABLE',
    moderation_status: 'APPROVED',
    boost_used: false,
    due_date: new Date(now + 20 * HOUR).toISOString()
  };

  // Disabled by default via remote feature flag
  assert.equal(
    evaluateBoostEligibility({
      request: urgentReq,
      userId: 'user-1',
      remoteConfig: { rewardedUrgencyBoostEnabled: false },
      lastUserBoostAt: null,
      nowMs: now
    }).reason,
    'FEATURE_DISABLED'
  );

  // Blocked if request has not passed human moderation approval
  assert.equal(
    evaluateBoostEligibility({
      request: { ...urgentReq, moderation_status: 'PENDING_REVIEW' },
      userId: 'user-1',
      remoteConfig: { rewardedUrgencyBoostEnabled: true },
      lastUserBoostAt: null,
      nowMs: now
    }).reason,
    'NOT_APPROVED'
  );

  // Eligible when flag is enabled
  const ok = evaluateBoostEligibility({
    request: urgentReq,
    userId: 'user-1',
    remoteConfig: { rewardedUrgencyBoostEnabled: true, rewardedFrequencyMinutes: 240, urgencyBoostDurationMinutes: 10 },
    lastUserBoostAt: null,
    nowMs: now
  });
  assert.equal(ok.eligible, true);
  assert.equal(ok.durationMinutes, 10);

  // Blocked if already boosted once
  assert.equal(
    evaluateBoostEligibility({
      request: { ...urgentReq, boost_used: true },
      userId: 'user-1',
      remoteConfig: { rewardedUrgencyBoostEnabled: true },
      lastUserBoostAt: null,
      nowMs: now
    }).reason,
    'ALREADY_BOOSTED_ONCE'
  );

  // Blocked if within 240-min user cooldown
  assert.equal(
    evaluateBoostEligibility({
      request: urgentReq,
      userId: 'user-1',
      remoteConfig: { rewardedUrgencyBoostEnabled: true, rewardedFrequencyMinutes: 240 },
      lastUserBoostAt: new Date(now - 60 * 60 * 1000).toISOString(),
      nowMs: now
    }).reason,
    'USER_COOLDOWN_ACTIVE'
  );

  // Blocked if non-urgent (due in 15 days)
  assert.equal(
    evaluateBoostEligibility({
      request: { ...urgentReq, due_date: new Date(now + 15 * 24 * HOUR).toISOString() },
      userId: 'user-1',
      remoteConfig: { rewardedUrgencyBoostEnabled: true },
      lastUserBoostAt: null,
      nowMs: now
    }).reason,
    'NOT_URGENT_TIER'
  );
});

test('AdMob SSV ECDSA-SHA256 verification succeeds on valid Google-style signature and rejects tampering', () => {
  const { publicKey, privateKey } = crypto.generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
  const publicPem = publicKey.export({ type: 'spki', format: 'pem' });

  const unsignedQuery = 'ad_network=5450213213286189855&ad_unit=7846374342&custom_data=%7B%22requestId%22%3A%2211111111-1111-4111-8111-111111111111%22%7D&reward_amount=1&reward_item=urgency_boost&timestamp=1732100000000&transaction_id=tx-abc-123&user_id=user-1';
  const signer = crypto.createSign('SHA256');
  signer.update(unsignedQuery, 'utf8');
  signer.end();
  const signature = signer.sign(privateKey).toString('base64url');
  const fullQuery = `${unsignedQuery}&signature=${signature}&key_id=3335741209`;

  assert.equal(verifySsvSignatureWithPem(fullQuery, signature, publicPem), true);
  assert.equal(verifySsvSignatureWithPem(fullQuery.replace('tx-abc-123', 'tx-tampered'), signature, publicPem), false);
  assert.deepEqual(
    parseSsvCustomData('{"requestId":"11111111-1111-4111-8111-111111111111"}'),
    { requestId: '11111111-1111-4111-8111-111111111111' }
  );
});

test('Private bill image validation inspects magic bytes, accepts PNG/JPEG/WebP, and rejects PDFs & spoofed files', () => {
  const pngBuf = Buffer.from([
    0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
    0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01
  ]);
  assert.equal(detectMimeFromMagicBytes(pngBuf), 'image/png');
  const meta = validateDocumentUpload(pngBuf, '../../bill_photo.png');
  assert.equal(meta.mimeType, 'image/png');
  assert.equal(meta.sanitizedFilename, 'bill_photo.png');

  const pdfBuf = Buffer.from('%PDF-1.7\n1 0 obj\n<<>>\nendobj\n');
  assert.throws(() => validateDocumentUpload(pdfBuf, 'invoice.pdf'), /UNSUPPORTED_FILE_TYPE|Only genuine JPEG/);

  const spoofedExe = Buffer.from('MZ\x90\x00This is not an image file at all');
  assert.throws(() => validateDocumentUpload(spoofedExe, 'fake.jpg'), /UNSUPPORTED_FILE_TYPE|Only genuine JPEG/);
});

test('Password hashing and verification works securely', async () => {
  const hash = await hashPassword('ShyaamStrongPass#2026');
  assert.equal(await verifyPassword(hash, 'ShyaamStrongPass#2026'), true);
  assert.equal(await verifyPassword(hash, 'WrongPassword'), false);
});

test('formatAssistanceRequest masks bill reference for public viewers and respects privacy visibility', () => {
  const row = {
    id: 'req-1',
    beneficiary_id: 'owner-1',
    beneficiary_display_name: 'Riya Sharma',
    beneficiary_full_name: 'Riya Sharma',
    category: 'EDUCATION',
    institution_name: 'City College',
    bill_reference: 'INV-2026-984512',
    bill_amount: 12000,
    outstanding_amount: 12000,
    amount_confirmed_so_far: 0,
    due_date: new Date(Date.now() + 20 * HOUR).toISOString(),
    description: 'Semester tuition fee',
    city: 'Pune',
    state: 'Maharashtra',
    document_id: 'doc-1',
    document_filename: 'fee_receipt.pdf',
    public_visibility: 'ANONYMOUS',
    verification_status: 'VERIFIED',
    assistance_status: 'AVAILABLE',
    boost_used: false,
    boost_active_until: null,
    created_at: new Date().toISOString(),
    updated_at: new Date().toISOString()
  };

  const publicView = formatAssistanceRequest(row, { viewerId: 'other-user' });
  assert.equal(publicView.beneficiaryPublicLabel, 'Anonymous Beneficiary');
  assert.ok(publicView.billReference.endsWith('4512'));
  assert.notEqual(publicView.billReference, 'INV-2026-984512');

  const ownerView = formatAssistanceRequest(row, { viewerId: 'owner-1' });
  assert.equal(ownerView.billReference, 'INV-2026-984512');
});
