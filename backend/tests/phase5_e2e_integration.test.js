import test from 'node:test';
import assert from 'node:assert/strict';
import fsp from 'node:fs/promises';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import express from 'express';

import { env } from '../src/config/env.js';
import { pool } from '../src/db/pool.js';
import { signAccessToken } from '../src/middleware/auth.js';
import { errorHandler } from '../src/middleware/errorHandler.js';
import requestsRouter from '../src/routes/v1/requests.js';
import contactsRouter from '../src/routes/v1/contacts.js';
import adsRouter from '../src/routes/v1/ads.js';
import adminRouter from '../src/routes/v1/admin.js';
import { resetAdminRoleColumnCacheForTest } from '../src/services/configService.js';

const VALID_PNG_BYTES = Buffer.from([
  0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a,
  0x00, 0x00, 0x00, 0x0d, 0x49, 0x48, 0x44, 0x52,
  0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01
]);
const VALID_PDF_BYTES = Buffer.from('%PDF-1.7\n1 0 obj\n<<>>\nendobj\n%%EOF\n', 'ascii');

async function withMockedIntegratedServer(queryHandler, fn) {
  const originalQuery = pool.query.bind(pool);
  const originalConnect = pool.connect.bind(pool);

  pool.query = async (text, params = []) => queryHandler(String(text), params);
  pool.connect = async () => ({
    query: async (text, params = []) => {
      const normalized = String(text).trim().toUpperCase();
      if (normalized === 'BEGIN' || normalized === 'COMMIT' || normalized === 'ROLLBACK') {
        return { rows: [] };
      }
      return queryHandler(String(text), params);
    },
    release: () => {}
  });

  const app = express();
  app.use(express.json());
  app.use('/v1/requests', requestsRouter);
  app.use('/v1/contacts', contactsRouter);
  app.use('/v1/ads', adsRouter);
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
    pool.connect = originalConnect;
    await new Promise((resolve) => server.close(resolve));
  }
}

test('Phase 5 E2E: idempotent request creation, blocked-upload retry safety, moderation history privacy, helper bill visibility & proxy headers', async () => {
  const tempDir = await fsp.mkdtemp(path.join(os.tmpdir(), 'shyaam-p5-e2e-'));
  const origUploadDir = env.localUploadDir;
  const origUploadsEnabled = env.uploadsEnabled;
  env.localUploadDir = tempDir;
  resetAdminRoleColumnCacheForTest();

  const benId = '11111111-1111-4111-8111-111111111101';
  const helperId = '11111111-1111-4111-8111-111111111102';
  const modId = '11111111-1111-4111-8111-111111111103';

  const benDir = path.join(tempDir, benId);
  await fsp.mkdir(benDir, { recursive: true });
  await fsp.writeFile(path.join(benDir, 'bill_img.png'), VALID_PNG_BYTES);
  await fsp.writeFile(path.join(benDir, 'bill_doc.pdf'), VALID_PDF_BYTES);

  const users = new Map([
    [
      benId,
      {
        id: benId,
        email: 'asha@shyaam.org',
        mobile_number: '+919876543210',
        full_name: 'Asha Devi',
        display_name: 'Asha',
        city: 'Pune',
        state: 'Maharashtra',
        public_visibility: 'FIRST_NAME_ONLY',
        recognition_preference: 'PUBLIC_DISPLAY_NAME',
        is_admin: false,
        email_verified: true,
        account_status: 'ACTIVE',
        created_at: new Date().toISOString()
      }
    ],
    [
      helperId,
      {
        id: helperId,
        email: 'rohan@shyaam.org',
        mobile_number: '+919876500001',
        full_name: 'Rohan Kumar',
        display_name: 'Rohan',
        city: 'Mumbai',
        state: 'Maharashtra',
        public_visibility: 'FIRST_NAME_ONLY',
        recognition_preference: 'PUBLIC_DISPLAY_NAME',
        is_admin: false,
        email_verified: true,
        account_status: 'ACTIVE',
        created_at: new Date().toISOString()
      }
    ],
    [
      modId,
      {
        id: modId,
        email: 'moderator@shyaam.org',
        mobile_number: '+919876500002',
        full_name: 'Priya Moderator',
        display_name: 'Mod Priya',
        city: 'Delhi',
        state: 'Delhi',
        public_visibility: 'FIRST_NAME_ONLY',
        recognition_preference: 'OPT_OUT',
        is_admin: true,
        admin_role: 'MODERATOR',
        email_verified: true,
        account_status: 'ACTIVE',
        created_at: new Date().toISOString()
      }
    ]
  ]);

  const requests = [];
  const contactPrefs = new Map();
  const moderationDecisions = [];
  const auditEvents = [];
  const docs = [
    {
      id: '33333333-3333-4333-8333-333333333301',
      request_id: null,
      owner_id: benId,
      storage_provider: 'local_private',
      storage_key: `${benId}/bill_img.png`,
      original_filename: 'hospital_bill.png',
      mime_type: 'image/png',
      size_bytes: VALID_PNG_BYTES.length,
      attachment_kind: 'IMAGE',
      pdf_page_count: null,
      cloudinary_resource_type: null,
      cloudinary_delivery_type: null,
      cloudinary_format: null,
      cloudinary_master_key: null,
      cloudinary_display_key: null,
      cloudinary_thumbnail_key: null,
      sort_order: 0,
      created_at: new Date().toISOString()
    },
    {
      id: '33333333-3333-4333-8333-333333333302',
      request_id: null,
      owner_id: benId,
      storage_provider: 'local_private',
      storage_key: `${benId}/bill_doc.pdf`,
      original_filename: 'hospital_invoice.pdf',
      mime_type: 'application/pdf',
      size_bytes: VALID_PDF_BYTES.length,
      attachment_kind: 'PDF',
      pdf_page_count: 2,
      cloudinary_resource_type: null,
      cloudinary_delivery_type: null,
      cloudinary_format: null,
      cloudinary_master_key: null,
      cloudinary_display_key: null,
      cloudinary_thumbnail_key: null,
      sort_order: 1,
      created_at: new Date().toISOString()
    }
  ];

  const queryHandler = (sql, params = []) => {
    if (sql.includes('information_schema.columns')) {
      return { rows: [{ '?column?': 1 }] };
    }
    if (sql.includes('SELECT admin_role FROM users WHERE id = $1')) {
      const u = users.get(params[0]);
      return { rows: u ? [{ admin_role: u.admin_role || null }] : [] };
    }
    if (sql.includes('FROM users') && sql.includes('WHERE id = $1')) {
      const u = users.get(params[0]);
      return { rows: u ? [u] : [] };
    }
    if (sql.includes('INSERT INTO audit_events')) {
      auditEvents.push({ id: `audit-${auditEvents.length + 1}`, params });
      return { rows: [{ id: `audit-${auditEvents.length}` }] };
    }
    if (sql.includes('INSERT INTO notifications')) {
      return { rows: [{ id: 'notif-1' }] };
    }
    if (sql.includes('FROM assistance_requests') && sql.includes('COUNT(*)::int AS cnt') && sql.includes('beneficiary_id = $1')) {
      return { rows: [{ cnt: requests.length }] };
    }
    if (sql.includes('FROM assistance_requests ar') && sql.includes('ar.idempotency_key = $2')) {
      const hit = requests.find((r) => r.beneficiary_id === params[0] && r.idempotency_key === params[1]);
      return { rows: hit ? [hit] : [] };
    }
    if (sql.includes('INSERT INTO assistance_requests')) {
      const [
        beneficiaryId, category, institutionName, billReference,
        billAmount, outstandingAmount, dueDate, description,
        city, state, publicVisibility, helperBillVisibility,
        urgencyTier, urgencyScore, idempotencyKey
      ] = params;
      if (idempotencyKey && requests.some((r) => r.beneficiary_id === beneficiaryId && r.idempotency_key === idempotencyKey)) {
        const dupErr = new Error('duplicate idempotency_key');
        dupErr.code = '23505';
        dupErr.constraint = 'idx_requests_beneficiary_idempotency_key';
        throw dupErr;
      }
      const owner = users.get(beneficiaryId);
      const id = '22222222-2222-4222-8222-222222222201';
      const created = {
        id,
        beneficiary_id: beneficiaryId,
        beneficiary_display_name: owner.display_name,
        beneficiary_full_name: owner.full_name,
        beneficiary_account_status: owner.account_status,
        document_id: null,
        category,
        institution_name: institutionName,
        bill_reference: billReference,
        bill_amount: billAmount,
        outstanding_amount: outstandingAmount,
        amount_confirmed_so_far: 0,
        due_date: dueDate instanceof Date ? dueDate.toISOString() : new Date(dueDate).toISOString(),
        description,
        city,
        state,
        public_visibility: publicVisibility,
        helper_bill_visibility: Boolean(helperBillVisibility),
        helper_bill_visibility_updated_at: helperBillVisibility ? new Date().toISOString() : null,
        moderation_status: 'PENDING_REVIEW',
        moderation_note: null,
        moderated_at: null,
        verification_status: 'SUBMITTED',
        assistance_status: 'UNDER_REVIEW',
        urgency_tier: urgencyTier,
        urgency_score: urgencyScore,
        idempotency_key: idempotencyKey,
        created_at: new Date().toISOString(),
        updated_at: new Date().toISOString()
      };
      requests.push(created);
      docs.forEach((d) => {
        d.request_id = id;
      });
      created.document_id = docs[0].id;
      return { rows: [{ id }] };
    }
    if (sql.includes('INSERT INTO request_contact_preferences')) {
      const [requestId, beneficiaryId, whatsappNumber, alternativeEmail, instagramUrl, facebookUrl] = params;
      contactPrefs.set(requestId, {
        request_id: requestId,
        beneficiary_id: beneficiaryId,
        whatsapp_number: whatsappNumber,
        alternative_email: alternativeEmail,
        instagram_url: instagramUrl,
        facebook_url: facebookUrl
      });
      return { rows: [contactPrefs.get(requestId)] };
    }
    if (sql.includes('UPDATE assistance_requests') && sql.includes('SET moderation_status = $1')) {
      const [decision, note, moderatedBy, nextVerification, nextAssistance, urgencyTier, urgencyScore, reqId] = params;
      const target = requests.find((r) => r.id === reqId);
      if (!target) return { rows: [] };
      Object.assign(target, {
        moderation_status: decision,
        moderation_note: note,
        moderated_by: moderatedBy,
        moderated_at: new Date().toISOString(),
        verification_status: nextVerification,
        assistance_status: nextAssistance,
        urgency_tier: urgencyTier,
        urgency_score: urgencyScore,
        updated_at: new Date().toISOString()
      });
      return { rows: [target] };
    }
    if (sql.includes('INSERT INTO request_moderation_decisions')) {
      const [requestId, adminId, previousStatus, decision, note] = params;
      const admin = users.get(adminId);
      moderationDecisions.unshift({
        id: `44444444-4444-4444-8444-44444444440${moderationDecisions.length + 1}`,
        request_id: requestId,
        admin_id: adminId,
        admin_name: admin?.display_name || 'Moderator',
        previous_status: previousStatus,
        decision,
        note,
        created_at: new Date().toISOString()
      });
      return { rows: [moderationDecisions[0]] };
    }
    if (sql.includes('FROM request_moderation_decisions rmd')) {
      const list = moderationDecisions.filter((d) => d.request_id === params[0]);
      return { rows: list };
    }
    if (sql.includes('UPDATE assistance_requests') && sql.includes('SET helper_bill_visibility = $1')) {
      const target = requests.find((r) => r.id === params[1]);
      if (!target) return { rows: [] };
      target.helper_bill_visibility = Boolean(params[0]);
      target.helper_bill_visibility_updated_at = new Date().toISOString();
      target.updated_at = new Date().toISOString();
      return { rows: [target] };
    }
    if (sql.includes('ar.id AS request_id') && sql.includes('JOIN documents d')) {
      const target = requests.find((r) => r.id === params[0]);
      if (!target) return { rows: [] };
      const targetDoc = sql.includes('AND d.id = $2') ? docs.find((d) => d.id === params[1]) : docs[0];
      if (!targetDoc) return { rows: [] };
      return {
        rows: [
          {
            ...targetDoc,
            request_id: target.id,
            beneficiary_id: target.beneficiary_id,
            moderation_status: target.moderation_status,
            assistance_status: target.assistance_status,
            helper_bill_visibility: target.helper_bill_visibility,
            beneficiary_account_status: target.beneficiary_account_status,
            document_id: targetDoc.id
          }
        ]
      };
    }
    if (sql.includes('FROM assistance_requests')) {
      const idParam = params[0];
      const hit = requests.find((r) => r.id === idParam);
      if (sql.includes('WHERE ar.id = $1') || sql.includes('WHERE id = $1')) {
        return { rows: hit ? [hit] : [] };
      }
      return { rows: requests };
    }
    if (sql.includes('FROM documents')) {
      const reqId = params[0];
      return { rows: docs.filter((d) => d.request_id === reqId) };
    }
    return { rows: [] };
  };

  try {
    await withMockedIntegratedServer(queryHandler, async (baseUrl) => {
      const benToken = signAccessToken(users.get(benId));
      const helperToken = signAccessToken(users.get(helperId));
      const modToken = signAccessToken(users.get(modId));
      const idempotencyKey = 'p5-idem-0001';

      // 1. Beneficiary creates request with helperBillVisibility defaulting false
      const payload = {
        category: 'HEALTHCARE',
        institutionName: 'Pune Memorial Hospital',
        billReference: 'PMH-9876',
        billAmount: 4500,
        outstandingAmount: 4500,
        dueDate: Date.now() + 7 * 86400_000,
        description: 'Hospitalization bill verified with invoice.',
        city: 'Pune',
        state: 'Maharashtra',
        publicVisibility: 'FIRST_NAME_ONLY',
        helperBillVisibility: false,
        idempotencyKey,
        contactPreferences: {
          whatsappNumber: '+919876543210',
          alternativeEmail: 'asha.alt@shyaam.org'
        }
      };

      const createRes = await fetch(`${baseUrl}/v1/requests`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${benToken}`, 'Content-Type': 'application/json' },
        body: JSON.stringify(payload)
      });
      assert.equal(createRes.status, 201);
      const createdJson = await createRes.json();
      const requestId = createdJson.request.id;
      assert.equal(createdJson.request.moderationStatus, 'PENDING_REVIEW');
      assert.equal(createdJson.request.helperBillVisibility, false);

      // Duplicate submission with same idempotencyKey returns existing request instead of creating a duplicate
      const retryCreateRes = await fetch(`${baseUrl}/v1/requests`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${benToken}`, 'Content-Type': 'application/json' },
        body: JSON.stringify(payload)
      });
      assert.equal(retryCreateRes.status, 200);
      const retryJson = await retryCreateRes.json();
      assert.equal(retryJson.request.id, requestId);
      assert.equal(requests.length, 1);

      // 2. When UPLOADS_ENABLED=false, attachment upload fails clearly with 503 UPLOADS_DISABLED
      env.uploadsEnabled = false;
      const form = new FormData();
      form.append('file', new Blob([VALID_PNG_BYTES], { type: 'image/png' }), 'bill.png');
      const blockedUpload = await fetch(`${baseUrl}/v1/requests/${requestId}/document`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${benToken}` },
        body: form
      });
      assert.equal(blockedUpload.status, 503);
      const blockedUploadJson = await blockedUpload.json();
      assert.equal(blockedUploadJson.error.code, 'UPLOADS_DISABLED');

      // 3. Moderator reviews -> NEEDS_CHANGES -> APPROVED
      const needsChangesRes = await fetch(`${baseUrl}/v1/admin/requests/${requestId}/moderate`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${modToken}`, 'Content-Type': 'application/json' },
        body: JSON.stringify({ decision: 'NEEDS_CHANGES', note: 'Clarify bill date.' })
      });
      assert.equal(needsChangesRes.status, 200);

      const approveRes = await fetch(`${baseUrl}/v1/admin/requests/${requestId}/moderate`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${modToken}`, 'Content-Type': 'application/json' },
        body: JSON.stringify({ decision: 'APPROVED', note: 'Bill verified cleanly.' })
      });
      assert.equal(approveRes.status, 200);

      // 4. Owner reads GET /v1/requests/:id/moderation-history (moderator identity MUST be masked!)
      const ownerHistRes = await fetch(`${baseUrl}/v1/requests/${requestId}/moderation-history`, {
        headers: { Authorization: `Bearer ${benToken}` }
      });
      assert.equal(ownerHistRes.status, 200);
      const ownerHist = await ownerHistRes.json();
      assert.equal(ownerHist.items.length, 2);
      assert.equal(ownerHist.items[0].decision, 'APPROVED');
      assert.equal(ownerHist.items[0].adminId, null);
      assert.equal(ownerHist.items[0].adminName, 'Shyaam Moderator');

      // Admin sees full moderator attribution; unrelated helper is forbidden (403)
      const adminHistRes = await fetch(`${baseUrl}/v1/requests/${requestId}/moderation-history`, {
        headers: { Authorization: `Bearer ${modToken}` }
      });
      assert.equal(adminHistRes.status, 200);
      const adminHist = await adminHistRes.json();
      assert.equal(adminHist.items[0].adminId, modId);
      assert.equal(adminHist.items[0].adminName, 'Mod Priya');

      const helperHistRes = await fetch(`${baseUrl}/v1/requests/${requestId}/moderation-history`, {
        headers: { Authorization: `Bearer ${helperToken}` }
      });
      assert.equal(helperHistRes.status, 403);

      // 5. Approved request with helperBillVisibility=false hides images in GET /v1/requests/:id for Helper
      const helperDetailHidden = await fetch(`${baseUrl}/v1/requests/${requestId}`, {
        headers: { Authorization: `Bearer ${helperToken}` }
      });
      assert.equal(helperDetailHidden.status, 200);
      const helperDetailHiddenJson = await helperDetailHidden.json();
      assert.equal(helperDetailHiddenJson.request.images.length, 0);

      // 6. Beneficiary enables helper bill visibility -> GET /v1/requests/:id returns metadata & proxy streams PNG + PDF
      const enableVis = await fetch(`${baseUrl}/v1/requests/${requestId}/bill-visibility`, {
        method: 'PATCH',
        headers: { Authorization: `Bearer ${benToken}`, 'Content-Type': 'application/json' },
        body: JSON.stringify({ helperBillVisibility: true })
      });
      assert.equal(enableVis.status, 200);

      const helperDetailVisible = await fetch(`${baseUrl}/v1/requests/${requestId}`, {
        headers: { Authorization: `Bearer ${helperToken}` }
      });
      assert.equal(helperDetailVisible.status, 200);
      const helperDetailVisibleJson = await helperDetailVisible.json();
      assert.equal(helperDetailVisibleJson.request.images.length, 2);
      assert.equal(helperDetailVisibleJson.request.images[1].attachmentKind, 'PDF');
      assert.equal(helperDetailVisibleJson.request.images[1].pdfPageCount, 2);

      const pdfStreamRes = await fetch(`${baseUrl}/v1/requests/${requestId}/images/${docs[1].id}`, {
        headers: { Authorization: `Bearer ${helperToken}` }
      });
      assert.equal(pdfStreamRes.status, 200);
      assert.equal(pdfStreamRes.headers.get('content-type'), 'application/pdf');
      assert.equal(pdfStreamRes.headers.get('cache-control'), 'private, no-store');
      assert.equal(pdfStreamRes.headers.get('x-content-type-options'), 'nosniff');

      // 7. Immediate revocation hides attachments again
      await fetch(`${baseUrl}/v1/requests/${requestId}/bill-visibility`, {
        method: 'PATCH',
        headers: { Authorization: `Bearer ${benToken}`, 'Content-Type': 'application/json' },
        body: JSON.stringify({ helperBillVisibility: false })
      });
      const helperDetailRevoked = await fetch(`${baseUrl}/v1/requests/${requestId}`, {
        headers: { Authorization: `Bearer ${helperToken}` }
      });
      assert.equal((await helperDetailRevoked.json()).request.images.length, 0);
    });
  } finally {
    env.localUploadsEnabled = origUploadsEnabled;
    env.uploadsEnabled = origUploadsEnabled;
    env.localUploadDir = origUploadDir;
    await fsp.rm(tempDir, { recursive: true, force: true });
  }
});

test('Phase 5 E2E: two-step contact consent, partial channel reveal, and immediate revocation without leaking unshared details', async () => {
  const benId = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaa01';
  const helperId = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaa02';
  const reqId = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbb01';
  const offerId = 'cccccccc-cccc-4ccc-8ccc-cccccccccc01';

  const users = new Map([
    [
      benId,
      {
        id: benId,
        email: 'ben@shyaam.org',
        mobile_number: '+919999900001',
        full_name: 'Meera Nair',
        display_name: 'Meera',
        account_status: 'ACTIVE',
        is_admin: false
      }
    ],
    [
      helperId,
      {
        id: helperId,
        email: 'helper@shyaam.org',
        mobile_number: '+919999900002',
        full_name: 'Vikram Singh',
        display_name: 'Vikram',
        account_status: 'ACTIVE',
        is_admin: false
      }
    ]
  ]);

  let contactRequestRow = null;
  let consentRow = null;

  const queryHandler = (sql, params = []) => {
    if (sql.includes('information_schema.columns')) return { rows: [{ '?column?': 1 }] };
    if (sql.includes('FROM users') && sql.includes('WHERE id = $1')) {
      const u = users.get(params[0]);
      return { rows: u ? [u] : [] };
    }
    if (sql.includes('INSERT INTO audit_events') || sql.includes('INSERT INTO notifications')) {
      return { rows: [{ id: 'ev-1' }] };
    }
    if (sql.includes('FROM assistance_requests ar') && sql.includes('WHERE ar.id = $1')) {
      if (params[0] !== reqId) return { rows: [] };
      return {
        rows: [
          {
            id: reqId,
            beneficiary_id: benId,
            institution_name: 'City Care',
            assistance_status: 'AVAILABLE',
            moderation_status: 'APPROVED',
            beneficiary_account_status: 'ACTIVE'
          }
        ]
      };
    }
    if (sql.includes('INSERT INTO contact_requests')) {
      contactRequestRow = {
        id: offerId,
        assistance_request_id: params[2],
        donor_id: params[0],
        beneficiary_id: params[1],
        introduction_message: params[3],
        status: 'PENDING',
        created_at: new Date().toISOString(),
        accepted_at: null,
        donor_display_name: 'Vikram',
        donor_account_status: 'ACTIVE',
        beneficiary_account_status: 'ACTIVE',
        institution_name: 'City Care',
        request_assistance_status: 'AVAILABLE',
        request_moderation_status: 'APPROVED',
        pref_whatsapp_number: '+919811122233',
        pref_alternative_email: 'meera.help@shyaam.org',
        pref_instagram_url: 'https://instagram.com/meera_private',
        pref_facebook_url: null
      };
      return { rows: [{ id: offerId }] };
    }
    if (sql.includes('UPDATE contact_requests SET status = \'ACCEPTED\'')) {
      contactRequestRow.status = 'ACCEPTED';
      contactRequestRow.accepted_at = new Date().toISOString();
      return { rows: [contactRequestRow] };
    }
    if (sql.includes('INSERT INTO contact_consents')) {
      consentRow = {
        consent_id: 'dddddddd-dddd-4ddd-8ddd-dddddddddd01',
        selected_channels: params[4],
        shared_contact_detail: params[5],
        shared_methods: typeof params[6] === 'string' ? JSON.parse(params[6]) : params[6],
        consent_status: 'GRANTED',
        consent_granted_at: new Date().toISOString(),
        consent_revoked_at: null
      };
      return { rows: [{ id: consentRow.consent_id }] };
    }
    if (sql.includes('UPDATE contact_consents') && sql.includes("consent_status = 'REVOKED'")) {
      consentRow = {
        ...consentRow,
        consent_status: 'REVOKED',
        consent_revoked_at: new Date().toISOString()
      };
      return { rows: [{ id: consentRow.consent_id }] };
    }
    if (sql.includes('FROM contact_requests')) {
      if (!contactRequestRow) return { rows: [] };
      const joined = {
        ...contactRequestRow,
        consent_id: consentRow?.consent_id || null,
        selected_channels: consentRow?.selected_channels || null,
        shared_contact_detail: consentRow?.shared_contact_detail || null,
        shared_methods: consentRow?.shared_methods || null,
        consent_status: consentRow?.consent_status || null,
        consent_granted_at: consentRow?.consent_granted_at || null,
        consent_revoked_at: consentRow?.consent_revoked_at || null
      };
      return { rows: [joined] };
    }
    return { rows: [] };
  };

  await withMockedIntegratedServer(queryHandler, async (baseUrl) => {
    const benToken = signAccessToken(users.get(benId));
    const helperToken = signAccessToken(users.get(helperId));

    // 1. Helper submits offer -> zero PII returned
    const offerRes = await fetch(`${baseUrl}/v1/contacts`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${helperToken}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ assistanceRequestId: reqId, introMessage: 'Happy to pay directly.' })
    });
    assert.equal(offerRes.status, 201);
    const offerJson = await offerRes.json();
    assert.equal(offerJson.contactRequest.consent, null);
    assert.equal(JSON.stringify(offerJson).includes('meera_private'), false);

    // 2. Beneficiary accepts offer WITHOUT granting contact consent yet
    const acceptRes = await fetch(`${baseUrl}/v1/contacts/${offerId}/accept`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${benToken}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({})
    });
    assert.equal(acceptRes.status, 200);
    const blockedBeforeConsent = await fetch(`${baseUrl}/v1/contacts/${offerId}/shared-contact`, {
      headers: { Authorization: `Bearer ${helperToken}` }
    });
    assert.equal(blockedBeforeConsent.status, 403);

    // 3. Beneficiary grants consent ONLY for WHATSAPP & EMAIL (Instagram remains unshared!)
    const grantRes = await fetch(`${baseUrl}/v1/contacts/${offerId}/consent`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${benToken}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ selectedChannels: ['WHATSAPP', 'EMAIL'] })
    });
    assert.equal(grantRes.status, 200);

    const sharedRes = await fetch(`${baseUrl}/v1/contacts/${offerId}/shared-contact`, {
      headers: { Authorization: `Bearer ${helperToken}` }
    });
    assert.equal(sharedRes.status, 200);
    const sharedJson = await sharedRes.json();
    assert.deepEqual(sharedJson.selectedChannels, ['WHATSAPP', 'EMAIL']);
    assert.equal(sharedJson.sharedContacts.whatsappNumber, '+919811122233');
    assert.equal(sharedJson.sharedContacts.alternativeEmail, 'meera.help@shyaam.org');
    assert.equal(sharedJson.sharedContacts.instagramUrl, undefined);

    // 4. Beneficiary revokes consent -> helper immediately loses access (403)
    const revokeRes = await fetch(`${baseUrl}/v1/contacts/${offerId}/revoke-consent`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${benToken}` }
    });
    assert.equal(revokeRes.status, 200);

    const postRevoke = await fetch(`${baseUrl}/v1/contacts/${offerId}/shared-contact`, {
      headers: { Authorization: `Bearer ${helperToken}` }
    });
    assert.equal(postRevoke.status, 403);
  });
});

test('Phase 5 E2E: RBAC + Ad Control Centre 12-field update syncs to GET /v1/ads/config and supports rollback', async () => {
  resetAdminRoleColumnCacheForTest();
  const opsId = 'eeeeeeee-eeee-4eee-8eee-eeeeeeeeee01';
  const modId = 'eeeeeeee-eeee-4eee-8eee-eeeeeeeeee02';
  const users = new Map([
    [
      opsId,
      {
        id: opsId,
        email: 'ops@shyaam.org',
        mobile_number: '+919800000001',
        full_name: 'Ops Lead',
        display_name: 'Ops Lead',
        is_admin: true,
        admin_role: 'OPERATIONS',
        account_status: 'ACTIVE'
      }
    ],
    [
      modId,
      {
        id: modId,
        email: 'mod@shyaam.org',
        mobile_number: '+919800000002',
        full_name: 'Mod Only',
        display_name: 'Mod Only',
        is_admin: true,
        admin_role: 'MODERATOR',
        account_status: 'ACTIVE'
      }
    ]
  ]);

  let adsConfigValue = { configVersion: 1 };
  let adsConfigUpdatedAt = new Date().toISOString();
  const auditEvents = [];

  const queryHandler = (sql, params = []) => {
    if (sql.includes('information_schema.columns')) return { rows: [{ '?column?': 1 }] };
    if (sql.includes('SELECT admin_role FROM users WHERE id = $1')) {
      const u = users.get(params[0]);
      return { rows: u ? [{ admin_role: u.admin_role }] : [] };
    }
    if (sql.includes('FROM users') && sql.includes('WHERE id = $1')) {
      const u = users.get(params[0]);
      return { rows: u ? [u] : [] };
    }
    if (sql.includes("SELECT value, updated_at FROM remote_config WHERE key = 'ads'")) {
      return { rows: [{ value: adsConfigValue, updated_at: adsConfigUpdatedAt }] };
    }
    if (sql.includes('INSERT INTO remote_config (key, value, updated_at)')) {
      adsConfigValue = JSON.parse(params[0]);
      adsConfigUpdatedAt = new Date().toISOString();
      return { rows: [{ key: 'ads' }] };
    }
    if (sql.includes('INSERT INTO audit_events')) {
      const id = `99999999-9999-4999-8999-99999999990${auditEvents.length + 1}`;
      auditEvents.unshift({
        id,
        actor_id: params[0],
        actor_role: params[1],
        event_type: params[2],
        target_type: params[3],
        target_id: params[4],
        metadata: typeof params[5] === 'string' ? JSON.parse(params[5]) : params[5],
        created_at: new Date().toISOString(),
        actor_display_name: users.get(params[0])?.display_name || 'Ops Lead'
      });
      return { rows: [{ id }] };
    }
    if (sql.includes("FROM audit_events") && sql.includes("WHERE id = $1 AND target_type = 'remote_config'")) {
      const hit = auditEvents.find((a) => a.id === params[0]);
      return { rows: hit ? [hit] : [] };
    }
    if (sql.includes("FROM audit_events ae") && sql.includes("ae.target_type = 'remote_config'")) {
      return { rows: auditEvents };
    }
    return { rows: [] };
  };

  await withMockedIntegratedServer(queryHandler, async (baseUrl) => {
    const opsToken = signAccessToken(users.get(opsId));
    const modToken = signAccessToken(users.get(modId));

    // Moderator forbidden from changing ad config
    const modDenied = await fetch(`${baseUrl}/v1/admin/ads-config`, {
      method: 'PATCH',
      headers: { Authorization: `Bearer ${modToken}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ nativeAdEveryNOrganicCards: 5 })
    });
    assert.equal(modDenied.status, 403);

    // Operations updates multiple fields (keeping liveAdsEnabled=false & rewardedUrgencyBoostEnabled=false)
    const patchRes = await fetch(`${baseUrl}/v1/admin/ads-config`, {
      method: 'PATCH',
      headers: { Authorization: `Bearer ${opsToken}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({
        liveAdsEnabled: false,
        appOpenEnabled: false,
        nativeFeedEnabled: true,
        interstitialEnabled: true,
        bannerEnabled: false,
        rewardedUrgencyBoostEnabled: false,
        appOpenFrequencyMinutes: 180,
        interstitialCooldownSeconds: 420,
        interstitialTabSwitchEveryN: 12,
        nativeAdEveryNOrganicCards: 5,
        rewardedFrequencyMinutes: 300,
        urgencyBoostDurationMinutes: 15,
        reason: 'Phase 5 frequency tuning'
      })
    });
    assert.equal(patchRes.status, 200);
    const patchJson = await patchRes.json();
    assert.equal(patchJson.config.bannerEnabled, false);
    assert.equal(patchJson.config.nativeAdEveryNOrganicCards, 5);
    assert.equal(patchJson.config.appOpenFrequencyMinutes, 180);

    // Public /v1/ads/config endpoint served to Android reflects all 12 fields immediately
    const publicAds = await fetch(`${baseUrl}/v1/ads/config`);
    assert.equal(publicAds.status, 200);
    const publicAdsJson = await publicAds.json();
    assert.equal(publicAdsJson.config.bannerEnabled, false);
    assert.equal(publicAdsJson.config.appOpenEnabled, false);
    assert.equal(publicAdsJson.config.interstitialCooldownSeconds, 420);
    assert.equal(publicAdsJson.config.interstitialTabSwitchEveryN, 12);
    assert.equal(publicAdsJson.config.nativeAdEveryNOrganicCards, 5);
    assert.equal(publicAdsJson.config.rewardedFrequencyMinutes, 300);
    assert.equal(publicAdsJson.config.urgencyBoostDurationMinutes, 15);
    assert.equal(publicAdsJson.config.liveAdsEnabled, false);
    assert.equal(publicAdsJson.config.rewardedUrgencyBoostEnabled, false);

    // Rollback to second update after changing nativeAdEveryNOrganicCards
    const firstAuditId = auditEvents[0].id;
    await fetch(`${baseUrl}/v1/admin/ads-config`, {
      method: 'PATCH',
      headers: { Authorization: `Bearer ${opsToken}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ nativeAdEveryNOrganicCards: 11, reason: 'Temporary adjustment' })
    });
    const rollbackRes = await fetch(`${baseUrl}/v1/admin/ads-config/rollback`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${opsToken}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ auditEventId: firstAuditId, reason: 'Restore Phase 5 tuning' })
    });
    assert.equal(rollbackRes.status, 200);
    const afterRollbackPublic = await (await fetch(`${baseUrl}/v1/ads/config`)).json();
    assert.equal(afterRollbackPublic.config.nativeAdEveryNOrganicCards, 5);
  });
});
