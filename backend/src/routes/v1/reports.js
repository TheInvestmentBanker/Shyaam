import express from 'express';
import { z } from 'zod';
import { query } from '../../db/pool.js';
import { requireAuth } from '../../middleware/auth.js';
import { AppError, asyncHandler } from '../../middleware/errorHandler.js';
import { recordAuditEvent } from '../../services/auditService.js';

const router = express.Router();

const createReportSchema = z.object({
  reportedUserId: z.string().uuid(),
  assistanceRequestId: z.string().uuid().optional().nullable(),
  reportCategory: z.enum([
    'SUSPECTED_FRAUD',
    'FORGED_DOCUMENT',
    'HARASSMENT',
    'DUPLICATE_REQUEST',
    'PAYMENT_SOLICITATION',
    'OTHER'
  ]),
  description: z.string().trim().min(10).max(1500)
});

router.post('/', requireAuth, asyncHandler(async (req, res) => {
  const input = createReportSchema.parse(req.body);
  if (input.reportedUserId === req.user.id) {
    throw new AppError(400, 'SELF_REPORT', 'You cannot report your own account.');
  }

  const inserted = await query(
    `INSERT INTO user_reports (reporter_id, reported_user_id, assistance_request_id, report_category, description)
     VALUES ($1, $2, $3, $4, $5)
     RETURNING id, status, created_at`,
    [
      req.user.id,
      input.reportedUserId,
      input.assistanceRequestId || null,
      input.reportCategory,
      input.description
    ]
  );

  await recordAuditEvent({
    actorId: req.user.id,
    actorRole: 'USER',
    eventType: 'SAFETY_REPORT_SUBMITTED',
    targetType: 'user_report',
    targetId: inserted.rows[0].id,
    metadata: { category: input.reportCategory },
    ipAddress: req.ip
  });

  res.status(201).json({
    report: {
      id: inserted.rows[0].id,
      status: inserted.rows[0].status,
      createdAt: new Date(inserted.rows[0].created_at).getTime()
    }
  });
}));

export default router;
