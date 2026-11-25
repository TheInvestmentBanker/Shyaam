import express from 'express';
import { z } from 'zod';
import { query, withTransaction } from '../../db/pool.js';
import { requireAuth } from '../../middleware/auth.js';
import { AppError, asyncHandler } from '../../middleware/errorHandler.js';
import { formatAssistanceRecord } from '../../utils/mappers.js';
import { createNotification } from '../../services/notificationService.js';
import { recordAuditEvent } from '../../services/auditService.js';

const router = express.Router();

const reportAssistanceSchema = z.object({
  assistanceRequestId: z.string().uuid(),
  reportedAmount: z.number().positive().max(10000000),
  evidenceReference: z.string().trim().max(240).optional()
});

const respondSchema = z.object({
  action: z.enum(['CONFIRM', 'DISPUTE']),
  evidenceReference: z.string().trim().max(240).optional()
});

const RECORD_SELECT = `
  SELECT r.*,
         donor.display_name AS donor_display_name,
         ben.display_name AS beneficiary_display_name,
         ben.full_name AS beneficiary_full_name,
         ar.institution_name,
         ar.public_visibility
  FROM assistance_records r
  JOIN users donor ON donor.id = r.donor_id
  JOIN users ben ON ben.id = r.beneficiary_id
  JOIN assistance_requests ar ON ar.id = r.assistance_request_id
`;

router.get('/', requireAuth, asyncHandler(async (req, res) => {
  const rows = await query(
    `${RECORD_SELECT}
     WHERE r.donor_id = $1 OR r.beneficiary_id = $1
     ORDER BY r.updated_at DESC
     LIMIT 100`,
    [req.user.id]
  );
  res.json({ items: rows.rows.map(formatAssistanceRecord) });
}));

router.post('/report', requireAuth, asyncHandler(async (req, res) => {
  const input = reportAssistanceSchema.parse(req.body);

  const reqRes = await query(
    `SELECT id, beneficiary_id, institution_name, assistance_status
     FROM assistance_requests
     WHERE id = $1`,
    [input.assistanceRequestId]
  );
  const request = reqRes.rows[0];
  if (!request) {
    throw new AppError(404, 'REQUEST_NOT_FOUND', 'Assistance request not found.');
  }
  if (request.beneficiary_id === req.user.id) {
    throw new AppError(400, 'SELF_ASSISTANCE_FORBIDDEN', 'You cannot report assistance on your own request.');
  }
  const nonReportableStatuses = new Set(['CLOSED', 'REJECTED', 'EXPIRED', 'WITHDRAWN', 'MUTUALLY_CONFIRMED', 'DOCUMENTED']);
  if (nonReportableStatuses.has(request.assistance_status)) {
    throw new AppError(400, 'REQUEST_NOT_ACTIVE', 'Assistance cannot be reported on a closed or already completed request.');
  }

  // Verify the donor actually had an accepted contact request for this bill
  const contactRes = await query(
    `SELECT id FROM contact_requests
     WHERE donor_id = $1 AND assistance_request_id = $2 AND status = 'ACCEPTED'
     LIMIT 1`,
    [req.user.id, request.id]
  );
  if (contactRes.rows.length === 0) {
    throw new AppError(
      403,
      'CONSENT_REQUIRED_FIRST',
      'You can report direct assistance only after the beneficiary accepts your help offer.'
    );
  }

  const recordId = await withTransaction(async (client) => {
    const inserted = await client.query(
      `INSERT INTO assistance_records (
         assistance_request_id, donor_id, beneficiary_id, reported_amount,
         donor_confirmation, beneficiary_confirmation, evidence_reference, confirmation_status
       )
       VALUES ($1, $2, $3, $4, TRUE, FALSE, $5, 'PENDING_CONFIRMATION')
       RETURNING id`,
      [request.id, req.user.id, request.beneficiary_id, input.reportedAmount, input.evidenceReference || null]
    );
    await client.query(
      `UPDATE assistance_requests
       SET assistance_status = 'HELP_REPORTED', updated_at = NOW()
       WHERE id = $1`,
      [request.id]
    );
    return inserted.rows[0].id;
  });

  await createNotification({
    userId: request.beneficiary_id,
    title: 'Assistance Reported — Please Confirm',
    message: `${req.user.display_name} reported direct bill assistance of ₹${input.reportedAmount} for ${request.institution_name}. Please confirm once verified.`,
    type: 'ASSISTANCE_REPORTED',
    relatedId: recordId
  });

  const full = await query(`${RECORD_SELECT} WHERE r.id = $1`, [recordId]);
  res.status(201).json({ record: formatAssistanceRecord(full.rows[0]) });
}));

router.post('/:id/respond', requireAuth, asyncHandler(async (req, res) => {
  const input = respondSchema.parse(req.body);

  const existing = await query(`SELECT * FROM assistance_records WHERE id = $1`, [req.params.id]);
  const record = existing.rows[0];
  if (!record) {
    throw new AppError(404, 'RECORD_NOT_FOUND', 'Assistance record not found.');
  }
  if (record.beneficiary_id !== req.user.id) {
    throw new AppError(403, 'FORBIDDEN', 'Only the beneficiary can confirm or dispute this assistance record.');
  }
  if (record.confirmation_status !== 'PENDING_CONFIRMATION') {
    throw new AppError(400, 'ALREADY_RESPONDED', 'This assistance record has already been processed.');
  }

  const confirmed = input.action === 'CONFIRM';

  await withTransaction(async (client) => {
    await client.query(
      `UPDATE assistance_records
       SET beneficiary_confirmation = $1,
           confirmation_status = $2,
           evidence_reference = COALESCE($3, evidence_reference),
           is_independently_documented = CASE WHEN COALESCE($3, evidence_reference) IS NOT NULL THEN TRUE ELSE is_independently_documented END,
           updated_at = NOW()
       WHERE id = $4`,
      [confirmed, confirmed ? 'MUTUALLY_CONFIRMED' : 'DISPUTED', input.evidenceReference ?? null, record.id]
    );

    if (confirmed) {
      const sumRes = await client.query(
        `SELECT COALESCE(SUM(reported_amount), 0) AS total_confirmed
         FROM assistance_records
         WHERE assistance_request_id = $1
           AND confirmation_status IN ('MUTUALLY_CONFIRMED', 'DOCUMENTED_SETTLEMENT')`,
        [record.assistance_request_id]
      );
      const totalConfirmed = Number(sumRes.rows[0].total_confirmed);
      const reqRow = (await client.query(
        `SELECT bill_amount, outstanding_amount FROM assistance_requests WHERE id = $1`,
        [record.assistance_request_id]
      )).rows[0];

      const fullyCovered = totalConfirmed >= Number(reqRow.outstanding_amount);
      await client.query(
        `UPDATE assistance_requests
         SET amount_confirmed_so_far = $1,
             assistance_status = CASE WHEN $2 THEN 'MUTUALLY_CONFIRMED' ELSE 'ASSISTANCE_IN_PROGRESS' END,
             updated_at = NOW()
         WHERE id = $3`,
        [totalConfirmed, fullyCovered, record.assistance_request_id]
      );
    } else {
      // Revert request status from HELP_REPORTED when no other pending reports exist
      const remainingPending = await client.query(
        `SELECT COUNT(*)::int AS cnt
         FROM assistance_records
         WHERE assistance_request_id = $1 AND confirmation_status = 'PENDING_CONFIRMATION'`,
        [record.assistance_request_id]
      );
      if (remainingPending.rows[0].cnt === 0) {
        await client.query(
          `UPDATE assistance_requests
           SET assistance_status = CASE WHEN amount_confirmed_so_far > 0 THEN 'ASSISTANCE_IN_PROGRESS' ELSE 'CONNECTED' END,
               updated_at = NOW()
           WHERE id = $1 AND assistance_status = 'HELP_REPORTED'`,
          [record.assistance_request_id]
        );
      }
    }
  });

  await createNotification({
    userId: record.donor_id,
    title: confirmed ? 'Assistance Mutually Confirmed' : 'Assistance Record Disputed',
    message: confirmed
      ? 'The beneficiary confirmed your direct assistance! Thank you for making a difference.'
      : 'The beneficiary flagged a discrepancy with the reported assistance record.',
    type: confirmed ? 'ASSISTANCE_CONFIRMED' : 'ASSISTANCE_DISPUTED',
    relatedId: record.id
  });

  await recordAuditEvent({
    actorId: req.user.id,
    actorRole: 'USER',
    eventType: confirmed ? 'ASSISTANCE_MUTUALLY_CONFIRMED' : 'ASSISTANCE_DISPUTED',
    targetType: 'assistance_record',
    targetId: record.id,
    metadata: { reportedAmount: Number(record.reported_amount) },
    ipAddress: req.ip
  });

  const full = await query(`${RECORD_SELECT} WHERE r.id = $1`, [record.id]);
  res.json({ record: formatAssistanceRecord(full.rows[0]) });
}));

export default router;
