import express from 'express';
import { z } from 'zod';
import { query, withTransaction } from '../../db/pool.js';
import { requireAdmin } from '../../middleware/auth.js';
import { AppError, asyncHandler } from '../../middleware/errorHandler.js';
import { formatAssistanceRequest, formatUserSelf } from '../../utils/mappers.js';
import { calculateUrgencyRanking } from '../../utils/urgencyEngine.js';
import { recordAuditEvent } from '../../services/auditService.js';
import { createNotification } from '../../services/notificationService.js';
import { getAdsRemoteConfig, updateAdsRemoteConfig } from '../../services/configService.js';

const router = express.Router();

// Every admin route strictly requires server-verified is_admin === true
router.use(requireAdmin);

const MODERATION_DECISIONS = ['PENDING_REVIEW', 'APPROVED', 'REJECTED', 'NEEDS_CHANGES'];

router.get('/overview', asyncHandler(async (_req, res) => {
  const [usersRes, reqRes, reportsRes, recordsRes, boostsRes] = await Promise.all([
    query(`SELECT COUNT(*)::int AS total, COUNT(*) FILTER (WHERE account_status = 'SUSPENDED')::int AS suspended FROM users WHERE account_status <> 'DELETED'`),
    query(`SELECT COUNT(*)::int AS total, COUNT(*) FILTER (WHERE moderation_status IN ('PENDING_REVIEW', 'NEEDS_CHANGES'))::int AS pending_verification FROM assistance_requests`),
    query(`SELECT COUNT(*)::int AS pending FROM user_reports WHERE status IN ('PENDING_REVIEW', 'INVESTIGATING')`),
    query(`SELECT COUNT(*)::int AS confirmed FROM assistance_records WHERE confirmation_status IN ('MUTUALLY_CONFIRMED', 'DOCUMENTED_SETTLEMENT')`),
    query(`SELECT COUNT(*)::int AS active FROM assistance_requests WHERE boost_active_until > NOW()`)
  ]);

  res.json({
    metrics: {
      totalUsers: usersRes.rows[0].total,
      suspendedUsers: usersRes.rows[0].suspended,
      totalRequests: reqRes.rows[0].total,
      pendingVerificationRequests: reqRes.rows[0].pending_verification,
      pendingReports: reportsRes.rows[0].pending,
      mutuallyConfirmedAssistance: recordsRes.rows[0].confirmed,
      activeUrgencyBoosts: boostsRes.rows[0].active
    }
  });
}));

router.get('/users', asyncHandler(async (_req, res) => {
  const rows = await query(
    `SELECT id, email, mobile_number, full_name, display_name, city, state,
            public_visibility, recognition_preference, is_admin, email_verified,
            account_status, created_at
     FROM users
     WHERE account_status <> 'DELETED'
     ORDER BY created_at DESC
     LIMIT 200`
  );
  res.json({ items: rows.rows.map(formatUserSelf) });
}));

router.post('/users/:id/status', asyncHandler(async (req, res) => {
  const { status } = z.object({ status: z.enum(['ACTIVE', 'SUSPENDED', 'UNDER_REVIEW']) }).parse(req.body);
  if (req.params.id === req.user.id && status !== 'ACTIVE') {
    throw new AppError(400, 'CANNOT_SUSPEND_SELF', 'Administrators cannot suspend their own active account.');
  }

  const updated = await query(
    `UPDATE users SET account_status = $1, updated_at = NOW() WHERE id = $2 RETURNING id, account_status`,
    [status, req.params.id]
  );
  if (updated.rows.length === 0) throw new AppError(404, 'USER_NOT_FOUND', 'User not found.');

  if (status === 'SUSPENDED') {
    await query(`UPDATE refresh_tokens SET revoked_at = NOW() WHERE user_id = $1`, [req.params.id]);
  }

  await recordAuditEvent({
    actorId: req.user.id,
    actorRole: 'ADMIN',
    eventType: `ADMIN_USER_STATUS_${status}`,
    targetType: 'user',
    targetId: req.params.id,
    ipAddress: req.ip
  });

  res.json({ success: true, userId: req.params.id, accountStatus: status });
}));

router.get('/requests', asyncHandler(async (req, res) => {
  const filterStatus = req.query.moderationStatus
    ? String(req.query.moderationStatus).toUpperCase()
    : null;
  const params = [];
  let whereSql = '';
  if (filterStatus && MODERATION_DECISIONS.includes(filterStatus)) {
    params.push(filterStatus);
    whereSql = `WHERE ar.moderation_status = $1`;
  }

  const rows = await query(
    `SELECT ar.*, u.display_name AS beneficiary_display_name, u.full_name AS beneficiary_full_name,
            d.original_filename AS document_filename,
            (
              SELECT COUNT(*)::int
              FROM documents d2
              WHERE d2.request_id = ar.id OR (ar.document_id IS NOT NULL AND d2.id = ar.document_id)
            ) AS image_count
     FROM assistance_requests ar
     JOIN users u ON u.id = ar.beneficiary_id
     LEFT JOIN documents d ON d.id = ar.document_id
     ${whereSql}
     ORDER BY
       CASE ar.moderation_status
         WHEN 'PENDING_REVIEW' THEN 0
         WHEN 'NEEDS_CHANGES' THEN 1
         WHEN 'APPROVED' THEN 2
         ELSE 3
       END ASC,
       ar.created_at DESC
     LIMIT 200`,
    params
  );

  // Batch load image metadata so admins can inspect every attached bill image before deciding
  const requestIds = rows.rows.map((r) => r.id);
  const legacyDocIds = rows.rows.map((r) => r.document_id).filter(Boolean);
  const imagesByRequest = new Map();

  if (requestIds.length > 0) {
    const docsRes = await query(
      `SELECT id, request_id, original_filename, mime_type, size_bytes, sort_order, created_at
       FROM documents
       WHERE request_id = ANY($1::uuid[]) OR id = ANY($2::uuid[])
       ORDER BY sort_order ASC, created_at ASC`,
      [requestIds, legacyDocIds]
    );
    const docIdToRequestId = new Map(
      rows.rows.filter((r) => r.document_id).map((r) => [r.document_id, r.id])
    );
    for (const doc of docsRes.rows) {
      const reqId = doc.request_id || docIdToRequestId.get(doc.id);
      if (!reqId) continue;
      if (!imagesByRequest.has(reqId)) imagesByRequest.set(reqId, []);
      const list = imagesByRequest.get(reqId);
      if (!list.some((existing) => existing.id === doc.id)) {
        list.push(doc);
      }
    }
  }

  res.json({
    items: rows.rows.map((r) =>
      formatAssistanceRequest(r, {
        viewerId: req.user.id,
        viewerIsAdmin: true,
        images: imagesByRequest.get(r.id) || []
      })
    )
  });
}));

router.get('/requests/:id/moderation-history', asyncHandler(async (req, res) => {
  const rows = await query(
    `SELECT rmd.id, rmd.request_id, rmd.admin_id, u.display_name AS admin_name,
            rmd.previous_status, rmd.decision, rmd.note, rmd.created_at
     FROM request_moderation_decisions rmd
     LEFT JOIN users u ON u.id = rmd.admin_id
     WHERE rmd.request_id = $1
     ORDER BY rmd.created_at DESC
     LIMIT 50`,
    [req.params.id]
  );
  res.json({
    items: rows.rows.map((r) => ({
      id: r.id,
      requestId: r.request_id,
      adminId: r.admin_id,
      adminName: r.admin_name || 'Moderator',
      previousStatus: r.previous_status,
      decision: r.decision,
      note: r.note || null,
      createdAt: new Date(r.created_at).getTime()
    }))
  });
}));

function resolveModerationTransition(row, input) {
  let decision = input.decision;
  if (!decision) {
    if (input.verificationStatus === 'VERIFIED' || input.verificationStatus === 'DOCUMENT_MATCHED') {
      decision = 'APPROVED';
    } else if (input.verificationStatus === 'REJECTED' || input.assistanceStatus === 'REJECTED') {
      decision = 'REJECTED';
    } else {
      decision = 'PENDING_REVIEW';
    }
  }

  let nextVerification = input.verificationStatus || row.verification_status;
  let nextAssistance = input.assistanceStatus || row.assistance_status;

  if (decision === 'APPROVED') {
    if (!input.verificationStatus || input.verificationStatus === 'UNDER_REVIEW') {
      nextVerification = 'VERIFIED';
    }
    if (!input.assistanceStatus && ['DRAFT', 'SUBMITTED', 'UNDER_REVIEW', 'REJECTED'].includes(row.assistance_status)) {
      nextAssistance = 'AVAILABLE';
    }
  } else if (decision === 'NEEDS_CHANGES') {
    nextVerification = 'UNDER_REVIEW';
    nextAssistance = 'UNDER_REVIEW';
  } else if (decision === 'REJECTED') {
    nextVerification = 'REJECTED';
    nextAssistance = 'REJECTED';
  } else {
    nextVerification = 'UNDER_REVIEW';
    nextAssistance = 'UNDER_REVIEW';
  }

  return { decision, nextVerification, nextAssistance };
}

router.post('/requests/:id/moderate', asyncHandler(async (req, res) => {
  const input = z.object({
    decision: z.enum(['PENDING_REVIEW', 'APPROVED', 'REJECTED', 'NEEDS_CHANGES']).optional(),
    verificationStatus: z.enum(['UNDER_REVIEW', 'VERIFIED', 'DOCUMENT_MATCHED', 'REJECTED']).optional(),
    assistanceStatus: z.enum(['UNDER_REVIEW', 'AVAILABLE', 'REJECTED', 'CLOSED']).optional(),
    note: z.string().trim().max(500).optional()
  }).refine(
    (v) => v.decision !== undefined || v.verificationStatus !== undefined || v.assistanceStatus !== undefined,
    { message: 'Provide a moderation decision (APPROVED, NEEDS_CHANGES, REJECTED, or PENDING_REVIEW).' }
  ).parse(req.body);

  const outcome = await withTransaction(async (client) => {
    const existing = await client.query(
      `SELECT * FROM assistance_requests WHERE id = $1 FOR UPDATE`,
      [req.params.id]
    );
    const row = existing.rows[0];
    if (!row) throw new AppError(404, 'REQUEST_NOT_FOUND', 'Assistance request not found.');

    const previousStatus = row.moderation_status || 'PENDING_REVIEW';
    const { decision, nextVerification, nextAssistance } = resolveModerationTransition(row, input);
    const calc = calculateUrgencyRanking({ ...row, verification_status: nextVerification });

    await client.query(
      `UPDATE assistance_requests
       SET moderation_status = $1,
           moderation_note = $2,
           moderated_by = $3,
           moderated_at = NOW(),
           verification_status = $4,
           assistance_status = $5,
           urgency_tier = $6,
           urgency_score = $7,
           updated_at = NOW()
       WHERE id = $8`,
      [
        decision,
        input.note || null,
        req.user.id,
        nextVerification,
        nextAssistance,
        calc.urgencyTier,
        calc.urgencyScore,
        row.id
      ]
    );

    await client.query(
      `INSERT INTO request_moderation_decisions (request_id, admin_id, previous_status, decision, note)
       VALUES ($1, $2, $3, $4, $5)`,
      [row.id, req.user.id, previousStatus, decision, input.note || null]
    );

    return { row, previousStatus, decision, nextVerification, nextAssistance };
  });

  const decisionLabels = {
    APPROVED: 'Approved and now visible in community discovery',
    NEEDS_CHANGES: 'Needs Changes — please update your request details or bill images',
    REJECTED: 'Rejected and not published publicly',
    PENDING_REVIEW: 'Pending Review by moderators'
  };

  await createNotification({
    userId: outcome.row.beneficiary_id,
    title: 'Request Moderation Update',
    message: `Your assistance request for ${outcome.row.institution_name} is now: ${decisionLabels[outcome.decision]}.${input.note ? ` Note: ${input.note}` : ''}`,
    type: 'REQUEST_MODERATION_UPDATE',
    relatedId: outcome.row.id
  });

  await recordAuditEvent({
    actorId: req.user.id,
    actorRole: 'ADMIN',
    eventType: `ADMIN_MODERATION_${outcome.decision}`,
    targetType: 'assistance_request',
    targetId: outcome.row.id,
    metadata: {
      previousStatus: outcome.previousStatus,
      decision: outcome.decision,
      verificationStatus: outcome.nextVerification,
      assistanceStatus: outcome.nextAssistance,
      note: input.note || null
    },
    ipAddress: req.ip
  });

  res.json({
    success: true,
    moderationStatus: outcome.decision,
    verificationStatus: outcome.nextVerification,
    assistanceStatus: outcome.nextAssistance,
    note: input.note || null
  });
}));

router.get('/reports', asyncHandler(async (_req, res) => {
  const rows = await query(
    `SELECT ur.*,
            rep.display_name AS reporter_name,
            target.display_name AS reported_name
     FROM user_reports ur
     JOIN users rep ON rep.id = ur.reporter_id
     JOIN users target ON target.id = ur.reported_user_id
     ORDER BY ur.created_at DESC
     LIMIT 150`
  );
  res.json({
    items: rows.rows.map((r) => ({
      id: r.id,
      reporterId: r.reporter_id,
      reporterName: r.reporter_name,
      reportedUserId: r.reported_user_id,
      reportedName: r.reported_name,
      assistanceRequestId: r.assistance_request_id,
      reportCategory: r.report_category,
      description: r.description,
      status: r.status,
      createdAt: new Date(r.created_at).getTime()
    }))
  });
}));

router.post('/reports/:id/status', asyncHandler(async (req, res) => {
  const { status } = z.object({ status: z.enum(['INVESTIGATING', 'RESOLVED', 'DISMISSED']) }).parse(req.body);
  const updated = await query(
    `UPDATE user_reports SET status = $1, reviewed_by = $2, reviewed_at = NOW() WHERE id = $3 RETURNING id`,
    [status, req.user.id, req.params.id]
  );
  if (updated.rows.length === 0) throw new AppError(404, 'REPORT_NOT_FOUND', 'Report not found.');

  await recordAuditEvent({
    actorId: req.user.id,
    actorRole: 'ADMIN',
    eventType: `ADMIN_REPORT_${status}`,
    targetType: 'user_report',
    targetId: req.params.id,
    ipAddress: req.ip
  });

  res.json({ success: true, reportId: req.params.id, status });
}));

router.get('/audit-logs', asyncHandler(async (_req, res) => {
  const rows = await query(
    `SELECT id, actor_id, actor_role, event_type, target_type, target_id, metadata, created_at
     FROM audit_events
     ORDER BY created_at DESC
     LIMIT 200`
  );
  res.json({
    items: rows.rows.map((r) => ({
      id: r.id,
      actorId: r.actor_id,
      actorRole: r.actor_role,
      eventType: r.event_type,
      targetType: r.target_type,
      targetId: r.target_id,
      metadata: r.metadata,
      createdAt: new Date(r.created_at).getTime()
    }))
  });
}));

router.get('/ads-config', asyncHandler(async (_req, res) => {
  res.json({ config: await getAdsRemoteConfig() });
}));

router.patch('/ads-config', asyncHandler(async (req, res) => {
  const patch = z.object({
    liveAdsEnabled: z.boolean().optional(),
    appOpenEnabled: z.boolean().optional(),
    nativeFeedEnabled: z.boolean().optional(),
    interstitialEnabled: z.boolean().optional(),
    bannerEnabled: z.boolean().optional(),
    rewardedUrgencyBoostEnabled: z.boolean().optional()
  }).parse(req.body);

  const next = await updateAdsRemoteConfig(patch);
  await recordAuditEvent({
    actorId: req.user.id,
    actorRole: 'ADMIN',
    eventType: 'ADMIN_UPDATED_ADS_CONFIG',
    targetType: 'remote_config',
    targetId: 'ads',
    metadata: patch,
    ipAddress: req.ip
  });
  res.json({ config: next });
}));

export default router;
