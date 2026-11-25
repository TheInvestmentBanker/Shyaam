import express from 'express';
import { z } from 'zod';
import { query, withTransaction } from '../../db/pool.js';
import { requireAuth } from '../../middleware/auth.js';
import { AppError, asyncHandler } from '../../middleware/errorHandler.js';
import { formatContactRequest } from '../../utils/mappers.js';
import { createNotification } from '../../services/notificationService.js';
import { recordAuditEvent } from '../../services/auditService.js';

const router = express.Router();

const createContactSchema = z.object({
  assistanceRequestId: z.string().uuid(),
  introductionMessage: z.string().trim().min(10, 'Please include a short respectful introduction.').max(1000)
});

const acceptContactSchema = z.object({
  selectedChannels: z.array(z.enum(['PHONE', 'WHATSAPP', 'EMAIL', 'INSTITUTION_DETAILS'])).min(1),
  sharedContactDetail: z.string().trim().min(4).max(300)
});

const CONTACT_SELECT = `
  SELECT cr.*,
         donor.display_name AS donor_display_name,
         donor.city AS donor_city,
         ben.display_name AS beneficiary_display_name,
         ben.full_name AS beneficiary_full_name,
         ar.institution_name,
         ar.category,
         ar.public_visibility,
         cc.id AS consent_id,
         cc.selected_channels,
         cc.shared_contact_detail,
         cc.consent_status,
         cc.granted_at AS consent_granted_at,
         cc.revoked_at AS consent_revoked_at
  FROM contact_requests cr
  JOIN users donor ON donor.id = cr.donor_id
  JOIN users ben ON ben.id = cr.beneficiary_id
  JOIN assistance_requests ar ON ar.id = cr.assistance_request_id
  LEFT JOIN contact_consents cc ON cc.contact_request_id = cr.id
`;

router.post('/', requireAuth, asyncHandler(async (req, res) => {
  const input = createContactSchema.parse(req.body);

  const reqRes = await query(
    `SELECT id, beneficiary_id, institution_name, assistance_status, moderation_status
     FROM assistance_requests
     WHERE id = $1`,
    [input.assistanceRequestId]
  );
  const request = reqRes.rows[0];
  if (!request || request.moderation_status !== 'APPROVED') {
    throw new AppError(404, 'REQUEST_NOT_FOUND', 'Assistance request not found.');
  }
  if (request.beneficiary_id === req.user.id) {
    throw new AppError(400, 'SELF_CONTACT_FORBIDDEN', 'You cannot send a help offer to your own request.');
  }
  if (['CLOSED', 'REJECTED', 'EXPIRED', 'WITHDRAWN', 'MUTUALLY_CONFIRMED', 'DOCUMENTED'].includes(request.assistance_status)) {
    throw new AppError(400, 'REQUEST_CLOSED', 'This assistance request is no longer accepting new offers.');
  }

  let createdId;
  try {
    createdId = await withTransaction(async (client) => {
      const inserted = await client.query(
        `INSERT INTO contact_requests (donor_id, beneficiary_id, assistance_request_id, introduction_message)
         VALUES ($1, $2, $3, $4)
         RETURNING id`,
        [req.user.id, request.beneficiary_id, request.id, input.introductionMessage]
      );
      await client.query(
        `UPDATE assistance_requests
         SET assistance_status = CASE WHEN assistance_status = 'AVAILABLE' THEN 'CONTACT_REQUESTED' ELSE assistance_status END,
             updated_at = NOW()
         WHERE id = $1`,
        [request.id]
      );
      return inserted.rows[0].id;
    });
  } catch (err) {
    if (err?.code === '23505') {
      throw new AppError(409, 'OFFER_ALREADY_EXISTS', 'You already have an active offer for this request.');
    }
    throw err;
  }

  await createNotification({
    userId: request.beneficiary_id,
    title: 'New Help Offer Received',
    message: `${req.user.display_name} offered to help with your ${request.institution_name} bill. Review and decide whether to share contact details.`,
    type: 'CONTACT_REQUEST_RECEIVED',
    relatedId: createdId
  });

  const full = await query(`${CONTACT_SELECT} WHERE cr.id = $1`, [createdId]);
  res.status(201).json({ contactRequest: formatContactRequest(full.rows[0], { includeConsentDetail: false }) });
}));

router.get('/sent', requireAuth, asyncHandler(async (req, res) => {
  const rows = await query(
    `${CONTACT_SELECT} WHERE cr.donor_id = $1 ORDER BY cr.created_at DESC LIMIT 100`,
    [req.user.id]
  );
  res.json({
    items: rows.rows.map((r) =>
      formatContactRequest(r, { includeConsentDetail: r.consent_status === 'GRANTED' })
    )
  });
}));

router.get('/received', requireAuth, asyncHandler(async (req, res) => {
  const rows = await query(
    `${CONTACT_SELECT} WHERE cr.beneficiary_id = $1 ORDER BY cr.created_at DESC LIMIT 100`,
    [req.user.id]
  );
  res.json({
    items: rows.rows.map((r) => formatContactRequest(r, { includeConsentDetail: true }))
  });
}));

router.post('/:id/accept', requireAuth, asyncHandler(async (req, res) => {
  const input = acceptContactSchema.parse(req.body);
  const existing = await query(`SELECT * FROM contact_requests WHERE id = $1`, [req.params.id]);
  const cr = existing.rows[0];
  if (!cr) throw new AppError(404, 'CONTACT_REQUEST_NOT_FOUND', 'Contact request not found.');
  if (cr.beneficiary_id !== req.user.id) {
    throw new AppError(403, 'FORBIDDEN', 'Only the beneficiary can grant contact consent.');
  }
  if (cr.status !== 'PENDING') {
    throw new AppError(400, 'INVALID_STATE', 'Only pending contact requests can be accepted.');
  }

  await withTransaction(async (client) => {
    await client.query(
      `UPDATE contact_requests SET status = 'ACCEPTED', accepted_at = NOW() WHERE id = $1`,
      [cr.id]
    );
    await client.query(
      `INSERT INTO contact_consents (contact_request_id, beneficiary_id, selected_channels, shared_contact_detail, consent_status)
       VALUES ($1, $2, $3, $4, 'GRANTED')
       ON CONFLICT (contact_request_id)
       DO UPDATE SET selected_channels = EXCLUDED.selected_channels,
                     shared_contact_detail = EXCLUDED.shared_contact_detail,
                     consent_status = 'GRANTED',
                     granted_at = NOW(),
                     revoked_at = NULL`,
      [cr.id, req.user.id, input.selectedChannels, input.sharedContactDetail]
    );
    await client.query(
      `UPDATE assistance_requests
       SET assistance_status = 'CONNECTED', updated_at = NOW()
       WHERE id = $1`,
      [cr.assistance_request_id]
    );
  });

  await createNotification({
    userId: cr.donor_id,
    title: 'Contact Consent Granted',
    message: 'The beneficiary accepted your help offer and shared direct contact details.',
    type: 'CONTACT_CONSENT_GRANTED',
    relatedId: cr.id
  });

  await recordAuditEvent({
    actorId: req.user.id,
    actorRole: 'USER',
    eventType: 'CONTACT_CONSENT_GRANTED',
    targetType: 'contact_request',
    targetId: cr.id,
    metadata: { channels: input.selectedChannels },
    ipAddress: req.ip
  });

  const full = await query(`${CONTACT_SELECT} WHERE cr.id = $1`, [cr.id]);
  res.json({ contactRequest: formatContactRequest(full.rows[0], { includeConsentDetail: true }) });
}));

router.post('/:id/reject', requireAuth, asyncHandler(async (req, res) => {
  const existing = await query(`SELECT * FROM contact_requests WHERE id = $1`, [req.params.id]);
  const cr = existing.rows[0];
  if (!cr) throw new AppError(404, 'CONTACT_REQUEST_NOT_FOUND', 'Contact request not found.');
  if (cr.beneficiary_id !== req.user.id) {
    throw new AppError(403, 'FORBIDDEN', 'Only the beneficiary can decline this contact request.');
  }
  if (cr.status !== 'PENDING') {
    throw new AppError(400, 'INVALID_STATE', 'Only pending contact requests can be declined.');
  }

  await query(`UPDATE contact_requests SET status = 'REJECTED', rejected_at = NOW() WHERE id = $1`, [cr.id]);

  await createNotification({
    userId: cr.donor_id,
    title: 'Contact Request Declined',
    message: 'The beneficiary has chosen not to proceed with this contact request.',
    type: 'CONTACT_REQUEST_REJECTED',
    relatedId: cr.id
  });

  const full = await query(`${CONTACT_SELECT} WHERE cr.id = $1`, [cr.id]);
  res.json({ contactRequest: formatContactRequest(full.rows[0], { includeConsentDetail: false }) });
}));

router.post('/:id/cancel', requireAuth, asyncHandler(async (req, res) => {
  const existing = await query(`SELECT * FROM contact_requests WHERE id = $1`, [req.params.id]);
  const cr = existing.rows[0];
  if (!cr) throw new AppError(404, 'CONTACT_REQUEST_NOT_FOUND', 'Contact request not found.');
  if (cr.donor_id !== req.user.id) {
    throw new AppError(403, 'FORBIDDEN', 'Only the sender can cancel this help offer.');
  }
  if (cr.status !== 'PENDING') {
    throw new AppError(400, 'INVALID_STATE', 'Only pending offers can be cancelled.');
  }

  await query(`UPDATE contact_requests SET status = 'CANCELLED' WHERE id = $1`, [cr.id]);
  res.json({ success: true });
}));

router.post('/:id/revoke-consent', requireAuth, asyncHandler(async (req, res) => {
  const existing = await query(`SELECT * FROM contact_requests WHERE id = $1`, [req.params.id]);
  const cr = existing.rows[0];
  if (!cr) throw new AppError(404, 'CONTACT_REQUEST_NOT_FOUND', 'Contact request not found.');
  if (cr.beneficiary_id !== req.user.id) {
    throw new AppError(403, 'FORBIDDEN', 'Only the beneficiary can revoke contact consent.');
  }

  await query(
    `UPDATE contact_consents
     SET consent_status = 'REVOKED', revoked_at = NOW()
     WHERE contact_request_id = $1`,
    [cr.id]
  );

  await createNotification({
    userId: cr.donor_id,
    title: 'Contact Consent Revoked',
    message: 'The beneficiary has revoked shared contact access for this request.',
    type: 'CONTACT_CONSENT_REVOKED',
    relatedId: cr.id
  });

  await recordAuditEvent({
    actorId: req.user.id,
    actorRole: 'USER',
    eventType: 'CONTACT_CONSENT_REVOKED',
    targetType: 'contact_request',
    targetId: cr.id,
    ipAddress: req.ip
  });

  const full = await query(`${CONTACT_SELECT} WHERE cr.id = $1`, [cr.id]);
  res.json({ contactRequest: formatContactRequest(full.rows[0], { includeConsentDetail: false }) });
}));

router.get('/:id/consent', requireAuth, asyncHandler(async (req, res) => {
  const full = await query(`${CONTACT_SELECT} WHERE cr.id = $1`, [req.params.id]);
  const row = full.rows[0];
  if (!row) throw new AppError(404, 'CONTACT_REQUEST_NOT_FOUND', 'Contact request not found.');

  const isParty = row.donor_id === req.user.id || row.beneficiary_id === req.user.id;
  if (!isParty && !req.user.is_admin) {
    throw new AppError(403, 'FORBIDDEN', 'You are not authorized to inspect this contact consent.');
  }

  // Strictly enforce consent_status === 'GRANTED' before releasing shared contact details
  const includeDetail = row.consent_status === 'GRANTED';
  res.json({ contactRequest: formatContactRequest(row, { includeConsentDetail: includeDetail }) });
}));

export default router;
