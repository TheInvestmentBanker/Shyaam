import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import fsp from 'node:fs/promises';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import express from 'express';
import { fileURLToPath } from 'node:url';

import { env } from '../src/config/env.js';
import { pool } from '../src/db/pool.js';
import { signAccessToken } from '../src/middleware/auth.js';
import { errorHandler } from '../src/middleware/errorHandler.js';
import requestsRouter, {
  evaluateDocumentAccess,
  evaluateBillVisibilityUpdate,
  PUBLIC_ACTIVE_ASSISTANCE_STATUSES
} from '../src/routes/v1/requests.js';
import { formatAssistanceRequest, formatContactRequest } from '../src/utils/mappers.js';
import { evaluateContactRetrievalAuthorization } from '../src/utils/contactValidation.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const migrationsDir = path.resolve(__dirname, '../migrations');

const VALID_PNG_BYTES = Buffer.from([
  0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a,
  0x00, 0x00, 0x00, 0x0d, 0x49, 0x48, 0x44, 0x52,
  0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01
]);
const VALID_PDF_BYTES = Buffer.from('%PDF-1.7\n1 0 obj\n<<>>\nendobj\n%%EOF\n', 'ascii');

async function withMockedRequestsServer(queryHandler, fn) {
  const originalQuery = pool.query.bind(pool);
  pool.query = async (text, params) => queryHandler(text, params);

  const app = express();
  app.use(express.json());
  app.use('/v1/requests', requestsRouter);
  app.use(errorHandler);

  const server = http.createServer(app);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const { port } = server.address();
  const baseUrl = `http://127.0.0.1:${port}`;
  try {
    return await fn(baseUrl);
  } finally {
    pool.query = originalQuery;
    await new Promise((resolve) => server.close(resolve));
  }
}

test('Migration 005 defines explicit FALSE default for helper_bill_visibility separate from contact_consents', () => {
  const files = fs.readdirSync(migrationsDir).filter((f) => f.endsWith('.sql')).sort();
  assert.ok(files.includes('004_cloudinary_and_pdf_attachments.sql'));
  assert.ok(files.includes('005_helper_bill_visibility.sql'));
  assert.ok(files.indexOf('005_helper_bill_visibility.sql') > files.indexOf('004_cloudinary_and_pdf_attachments.sql'));

  const sql = fs.readFileSync(path.join(migrationsDir, '005_helper_bill_visibility.sql'), 'utf8');
  assert.match(sql, /helper_bill_visibility\s+BOOLEAN\s+NOT NULL\s+DEFAULT\s+FALSE/i);
  assert.match(sql, /idx_requests_helper_bill_visibility/i);
  assert.equal(/ALTER TABLE\s+contact_consents/i.test(sql), false);
});

test('evaluateDocumentAccess enforces role, approval, lifecycle, and helper_bill_visibility rules strictly', () => {
  const baseRow = {
    id: 'req-1',
    beneficiary_id: 'owner-1',
    beneficiary_account_status: 'ACTIVE',
    moderation_status: 'APPROVED',
    assistance_status: 'AVAILABLE',
    helper_bill_visibility: true
  };

  // Unauthenticated blocked
  assert.deepEqual(evaluateDocumentAccess({ requestRow: baseRow, user: null }).statusCode, 401);

  // Approved + active + visibility enabled -> helper allowed
  assert.equal(evaluateDocumentAccess({ requestRow: baseRow, user: { id: 'helper-1', is_admin: false } }).allowed, true);
  assert.equal(
    evaluateDocumentAccess({
      requestRow: { ...baseRow, assistance_status: 'HELP_REPORTED' },
      user: { id: 'helper-1', is_admin: false }
    }).allowed,
    true
  );

  // Disabled visibility -> immediate helper denial
  const disabledRes = evaluateDocumentAccess({
    requestRow: { ...baseRow, helper_bill_visibility: false },
    user: { id: 'helper-1', is_admin: false }
  });
  assert.equal(disabledRes.allowed, false);
  assert.equal(disabledRes.statusCode, 403);
  assert.equal(disabledRes.code, 'BILL_VISIBILITY_DISABLED');

  // Pending / needs changes NEVER expose to helpers even if helper_bill_visibility = true
  for (const modStatus of ['PENDING_REVIEW', 'NEEDS_CHANGES', 'REJECTED']) {
    const res = evaluateDocumentAccess({
      requestRow: { ...baseRow, moderation_status: modStatus },
      user: { id: 'helper-1', is_admin: false }
    });
    assert.equal(res.allowed, false, `Helper must be blocked for moderation_status=${modStatus}`);
    assert.equal(res.statusCode, 403);
  }

  // Rejected, withdrawn, expired, closed, mutually_confirmed, documented blocked for helpers
  for (const status of ['DRAFT', 'SUBMITTED', 'UNDER_REVIEW', 'REJECTED', 'WITHDRAWN', 'EXPIRED', 'CLOSED', 'MUTUALLY_CONFIRMED', 'DOCUMENTED']) {
    const res = evaluateDocumentAccess({
      requestRow: { ...baseRow, assistance_status: status },
      user: { id: 'helper-1', is_admin: false }
    });
    assert.equal(res.allowed, false, `Helper must be blocked for assistance_status=${status}`);
    assert.equal(res.statusCode, 403);
  }

  // Suspended / deleted beneficiary hides request from helpers (404)
  assert.equal(
    evaluateDocumentAccess({
      requestRow: { ...baseRow, beneficiary_account_status: 'SUSPENDED' },
      user: { id: 'helper-1', is_admin: false }
    }).statusCode,
    404
  );

  // Owner and admin retain access across pending/rejected/disabled states
  assert.equal(
    evaluateDocumentAccess({
      requestRow: { ...baseRow, moderation_status: 'PENDING_REVIEW', helper_bill_visibility: false },
      user: { id: 'owner-1', is_admin: false }
    }).allowed,
    true
  );
  assert.equal(
    evaluateDocumentAccess({
      requestRow: { ...baseRow, moderation_status: 'REJECTED', assistance_status: 'REJECTED', helper_bill_visibility: false },
      user: { id: 'admin-1', is_admin: true }
    }).allowed,
    true
  );
});

test('evaluateBillVisibilityUpdate allows only beneficiary and protects terminal requests from enabling', () => {
  const activeRow = {
    id: 'req-1',
    beneficiary_id: 'owner-1',
    moderation_status: 'APPROVED',
    assistance_status: 'AVAILABLE',
    helper_bill_visibility: false
  };

  assert.equal(evaluateBillVisibilityUpdate({ requestRow: activeRow, userId: 'owner-1', nextVisibility: true }).allowed, true);
  assert.equal(evaluateBillVisibilityUpdate({ requestRow: activeRow, userId: 'owner-1', nextVisibility: false }).allowed, true);
  assert.equal(evaluateBillVisibilityUpdate({ requestRow: activeRow, userId: 'helper-1', nextVisibility: true }).statusCode, 403);
  assert.equal(evaluateBillVisibilityUpdate({ requestRow: activeRow, userId: 'admin-1', nextVisibility: true }).statusCode, 403);

  const terminalRow = { ...activeRow, assistance_status: 'CLOSED' };
  assert.equal(evaluateBillVisibilityUpdate({ requestRow: terminalRow, userId: 'owner-1', nextVisibility: true }).statusCode, 400);
  // Revocation remains permitted
  assert.equal(evaluateBillVisibilityUpdate({ requestRow: terminalRow, userId: 'owner-1', nextVisibility: false }).allowed, true);
});

test('End-to-end routes enforce beneficiary bill visibility toggle, helper image/PDF streaming, private no-store headers, and immediate revocation', async () => {
  const tempDir = await fsp.mkdtemp(path.join(os.tmpdir(), 'shyaam-vis-'));
  const origUploadDir = env.localUploadDir;
  env.localUploadDir = tempDir;

  const ownerDir = path.join(tempDir, 'owner-1');
  await fsp.mkdir(ownerDir, { recursive: true });
  await fsp.writeFile(path.join(ownerDir, 'bill_img_display.png'), VALID_PNG_BYTES);
  await fsp.writeFile(path.join(ownerDir, 'bill_doc.pdf'), VALID_PDF_BYTES);

  const users = new Map([
    ['owner-1', { id: 'owner-1', is_admin: false, account_status: 'ACTIVE', display_name: 'Asha' }],
    ['helper-1', { id: 'helper-1', is_admin: false, account_status: 'ACTIVE', display_name: 'Rohan' }],
    ['admin-1', { id: 'admin-1', is_admin: true, account_status: 'ACTIVE', display_name: 'Mod' }]
  ]);

  let requestState = {
    id: '11111111-1111-4111-8111-111111111111',
    beneficiary_id: 'owner-1',
    beneficiary_account_status: 'ACTIVE',
    beneficiary_display_name: 'Asha',
    beneficiary_full_name: 'Asha Devi',
    document_id: 'doc-img',
    category: 'HEALTHCARE',
    institution_name: 'City Hospital',
    bill_reference: 'INV-1234',
    bill_amount: 5000,
    outstanding_amount: 5000,
    amount_confirmed_so_far: 0,
    due_date: new Date(Date.now() + 5 * 86400_000).toISOString(),
    description: 'Hospital surgery bill.',
    city: 'Pune',
    state: 'Maharashtra',
    public_visibility: 'FIRST_NAME_ONLY',
    moderation_status: 'APPROVED',
    verification_status: 'VERIFIED',
    assistance_status: 'HELP_REPORTED',
    helper_bill_visibility: false,
    helper_bill_visibility_updated_at: null,
    created_at: new Date().toISOString(),
    updated_at: new Date().toISOString()
  };

  const docs = [
    {
      id: '22222222-2222-4222-8222-222222222221',
      storage_provider: 'local_private',
      storage_key: 'owner-1/bill_img_display.png',
      original_filename: 'bill_photo.png',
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
      id: '22222222-2222-4222-8222-222222222222',
      storage_provider: 'local_private',
      storage_key: 'owner-1/bill_doc.pdf',
      original_filename: 'hospital_bill.pdf',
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

  const auditLogs = [];

  const queryHandler = (sql, params = []) => {
    if (sql.includes('FROM users') && sql.includes('WHERE id = $1')) {
      const u = users.get(params[0]);
      return { rows: u ? [u] : [] };
    }
    if (sql.includes('INSERT INTO audit_events')) {
      auditLogs.push({ sql, params });
      return { rows: [{ id: 'audit-1' }] };
    }
    if (sql.includes('UPDATE assistance_requests') && sql.includes('SET helper_bill_visibility = $1')) {
      requestState = {
        ...requestState,
        helper_bill_visibility: Boolean(params[0]),
        helper_bill_visibility_updated_at: new Date().toISOString()
      };
      return { rows: [requestState] };
    }
    if (sql.includes('FROM assistance_requests') && sql.includes('JOIN documents d')) {
      if (params[0] !== requestState.id) return { rows: [] };
      const targetDoc = sql.includes('AND d.id = $2') ? docs.find((d) => d.id === params[1]) : docs[0];
      if (!targetDoc) return { rows: [] };
      return {
        rows: [{
          request_id: requestState.id,
          beneficiary_id: requestState.beneficiary_id,
          moderation_status: requestState.moderation_status,
          assistance_status: requestState.assistance_status,
          helper_bill_visibility: requestState.helper_bill_visibility,
          beneficiary_account_status: requestState.beneficiary_account_status,
          document_id: targetDoc.id,
          ...targetDoc
        }]
      };
    }
    if (sql.includes('FROM assistance_requests')) {
      if (sql.includes('WHERE') && params[0] && params[0] !== requestState.id) return { rows: [] };
      return { rows: [requestState] };
    }
    if (sql.includes('FROM documents')) {
      return { rows: docs };
    }
    return { rows: [] };
  };

  try {
    await withMockedRequestsServer(queryHandler, async (baseUrl) => {
      const ownerToken = signAccessToken(users.get('owner-1'));
      const helperToken = signAccessToken(users.get('helper-1'));
      const adminToken = signAccessToken(users.get('admin-1'));

      // 1. Public feed SQL includes HELP_REPORTED
      assert.ok(PUBLIC_ACTIVE_ASSISTANCE_STATUSES.has('HELP_REPORTED'));

      // 2. Unauthenticated helper blocked (401)
      const unauthRes = await fetch(`${baseUrl}/v1/requests/${requestState.id}/images`);
      assert.equal(unauthRes.status, 401);

      // 3. Initially disabled -> helper blocked with 403 BILL_VISIBILITY_DISABLED + private no-store
      const blockedHelperList = await fetch(`${baseUrl}/v1/requests/${requestState.id}/images`, {
        headers: { Authorization: `Bearer ${helperToken}` }
      });
      assert.equal(blockedHelperList.status, 403);
      assert.equal(blockedHelperList.headers.get('cache-control'), 'private, no-store');
      const blockedBody = await blockedHelperList.json();
      assert.equal(blockedBody.error.code, 'BILL_VISIBILITY_DISABLED');

      // 4. Admin can still view attachments & read visibility, but CANNOT change beneficiary's visibility
      const adminList = await fetch(`${baseUrl}/v1/requests/${requestState.id}/images`, {
        headers: { Authorization: `Bearer ${adminToken}` }
      });
      assert.equal(adminList.status, 200);
      const adminPatch = await fetch(`${baseUrl}/v1/requests/${requestState.id}/bill-visibility`, {
        method: 'PATCH',
        headers: {
          Authorization: `Bearer ${adminToken}`,
          'Content-Type': 'application/json'
        },
        body: JSON.stringify({ helperBillVisibility: true })
      });
      assert.equal(adminPatch.status, 403);

      // 5. Beneficiary enables visibility -> audit logged, helper can list and stream BOTH image and PDF
      const enableRes = await fetch(`${baseUrl}/v1/requests/${requestState.id}/bill-visibility`, {
        method: 'PATCH',
        headers: {
          Authorization: `Bearer ${ownerToken}`,
          'Content-Type': 'application/json'
        },
        body: JSON.stringify({ helperBillVisibility: true })
      });
      assert.equal(enableRes.status, 200);
      assert.equal(enableRes.headers.get('cache-control'), 'private, no-store');
      const enableJson = await enableRes.json();
      assert.equal(enableJson.helperBillVisibility, true);
      assert.equal(enableJson.helpersCanCurrentlyView, true);
      assert.equal(auditLogs.length, 1);

      const helperList = await fetch(`${baseUrl}/v1/requests/${requestState.id}/images`, {
        headers: { Authorization: `Bearer ${helperToken}` }
      });
      assert.equal(helperList.status, 200);
      assert.equal(helperList.headers.get('cache-control'), 'private, no-store');
      const helperListJson = await helperList.json();
      assert.equal(helperListJson.images.length, 2);
      // Must never leak storage identifiers or Cloudinary URLs
      const serialized = JSON.stringify(helperListJson);
      assert.equal(serialized.includes('storage_key'), false);
      assert.equal(serialized.includes('cloudinary'), false);

      // Stream image via backend proxy
      const imgRes = await fetch(`${baseUrl}/v1/requests/${requestState.id}/images/${docs[0].id}`, {
        headers: { Authorization: `Bearer ${helperToken}` }
      });
      assert.equal(imgRes.status, 200);
      assert.equal(imgRes.headers.get('content-type'), 'image/png');
      assert.equal(imgRes.headers.get('cache-control'), 'private, no-store');
      assert.equal(imgRes.headers.get('x-content-type-options'), 'nosniff');
      assert.deepEqual(Buffer.from(await imgRes.arrayBuffer()), VALID_PNG_BYTES);

      // Stream PDF via backend proxy
      const pdfRes = await fetch(`${baseUrl}/v1/requests/${requestState.id}/images/${docs[1].id}`, {
        headers: { Authorization: `Bearer ${helperToken}` }
      });
      assert.equal(pdfRes.status, 200);
      assert.equal(pdfRes.headers.get('content-type'), 'application/pdf');
      assert.equal(pdfRes.headers.get('cache-control'), 'private, no-store');
      assert.deepEqual(Buffer.from(await pdfRes.arrayBuffer()), VALID_PDF_BYTES);

      // 6. Pending moderation request MUST deny helper even if helper_bill_visibility = true
      requestState = { ...requestState, moderation_status: 'PENDING_REVIEW' };
      const pendingStreamRes = await fetch(`${baseUrl}/v1/requests/${requestState.id}/images/${docs[0].id}`, {
        headers: { Authorization: `Bearer ${helperToken}` }
      });
      assert.equal(pendingStreamRes.status, 403);
      requestState = { ...requestState, moderation_status: 'APPROVED' };

      // 7. Immediate revocation when beneficiary disables visibility -> documents remain intact for owner!
      const revokeRes = await fetch(`${baseUrl}/v1/requests/${requestState.id}/bill-visibility`, {
        method: 'PATCH',
        headers: {
          Authorization: `Bearer ${ownerToken}`,
          'Content-Type': 'application/json'
        },
        body: JSON.stringify({ helperBillVisibility: false })
      });
      assert.equal(revokeRes.status, 200);

      const postRevokeHelperImg = await fetch(`${baseUrl}/v1/requests/${requestState.id}/images/${docs[0].id}`, {
        headers: { Authorization: `Bearer ${helperToken}` }
      });
      assert.equal(postRevokeHelperImg.status, 403);
      assert.equal(postRevokeHelperImg.headers.get('cache-control'), 'private, no-store');

      // Beneficiary still owns and views all stored documents after disabling helper visibility
      assert.equal(docs.length, 2);
      const ownerDocRes = await fetch(`${baseUrl}/v1/requests/${requestState.id}/images/${docs[1].id}`, {
        headers: { Authorization: `Bearer ${ownerToken}` }
      });
      assert.equal(ownerDocRes.status, 200);
      assert.equal(ownerDocRes.headers.get('content-type'), 'application/pdf');
    });
  } finally {
    env.localUploadDir = origUploadDir;
    await fsp.rm(tempDir, { recursive: true, force: true });
  }
});

test('Bill visibility preference stays completely isolated from contact-sharing consent and mappers hide pending preference', () => {
  const pendingRow = {
    id: 'req-p',
    beneficiary_id: 'owner-1',
    beneficiary_display_name: 'Asha',
    category: 'EDUCATION',
    institution_name: 'College',
    bill_reference: 'REF-9988',
    bill_amount: 1000,
    outstanding_amount: 1000,
    due_date: new Date(Date.now() + 86400_000).toISOString(),
    description: 'Tuition bill assistance',
    city: 'Jaipur',
    state: 'Rajasthan',
    moderation_status: 'PENDING_REVIEW',
    assistance_status: 'UNDER_REVIEW',
    helper_bill_visibility: true,
    created_at: new Date().toISOString(),
    updated_at: new Date().toISOString()
  };

  // Pending public view hides helperBillVisibility = true and exposes zero private contact info
  const publicPending = formatAssistanceRequest(pendingRow, { viewerId: 'helper-1', viewerIsAdmin: false });
  assert.equal(publicPending.helperBillVisibility, false);
  assert.equal('contactPreferences' in publicPending, false);

  // Contact retrieval still requires explicit GRANTED contact consent regardless of helper_bill_visibility
  const authWithoutConsent = evaluateContactRetrievalAuthorization({
    requesterId: 'helper-1',
    contactRequest: { id: 'cr-1', donor_id: 'helper-1', beneficiary_id: 'owner-1', status: 'ACCEPTED' },
    consent: null,
    requestRow: { moderation_status: 'APPROVED', assistance_status: 'CONNECTED', helper_bill_visibility: true },
    helperAccountStatus: 'ACTIVE',
    beneficiaryAccountStatus: 'ACTIVE'
  });
  assert.equal(authWithoutConsent.allowed, false);

  const formattedContact = formatContactRequest(
    {
      id: 'cr-1',
      donor_id: 'helper-1',
      beneficiary_id: 'owner-1',
      assistance_request_id: 'req-p',
      status: 'ACCEPTED',
      created_at: new Date().toISOString(),
      consent_id: 'cc-1',
      consent_status: 'REVOKED',
      selected_channels: ['WHATSAPP'],
      shared_methods: { whatsappNumber: '+919876543210' }
    },
    { includeConsentDetail: true }
  );
  assert.equal(formattedContact.consent.sharedContacts, null);
});
