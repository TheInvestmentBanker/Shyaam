import express from 'express';
import multer from 'multer';
import { z } from 'zod';
import { query, withTransaction } from '../../db/pool.js';
import { env } from '../../config/env.js';
import { requireAuth, optionalAuth } from '../../middleware/auth.js';
import {
  requestSubmitIpLimiter,
  requestSubmitAccountLimiter,
  uploadRateLimiter,
  uploadAccountLimiter
} from '../../middleware/rateLimiter.js';
import { requireUploadsEnabled } from '../../middleware/uploadGuard.js';
import { AppError, asyncHandler } from '../../middleware/errorHandler.js';
import {
  calculateUrgencyRanking,
  evaluateBoostEligibility,
  sortRequestsByAuthoritativeUrgency,
  validateDueDateBounds,
  canModifyDueDate
} from '../../utils/urgencyEngine.js';
import {
  formatAssistanceRequest,
  formatPrivateContactPreferences
} from '../../utils/mappers.js';
import { canAccessDocumentAsAdmin } from '../../utils/adminRbac.js';
import {
  validateAndNormalizeContactPreferences,
  extractAvailableChannels
} from '../../utils/contactValidation.js';
import {
  MAX_ATTACHMENTS_PER_REQUEST,
  MAX_IMAGES_PER_REQUEST,
  MAX_PDFS_PER_REQUEST,
  assertUploadsEnabled,
  validateAndProcessAttachment,
  storePrivateDocument,
  readPrivateDocument,
  deletePrivateDocument
} from '../../services/storageService.js';
import { getAdsRemoteConfig } from '../../services/configService.js';
import { recordAuditEvent } from '../../services/auditService.js';

const router = express.Router();
const upload = multer({
  storage: multer.memoryStorage(),
  limits: {
    fileSize: env.maxUploadBytes,
    files: MAX_ATTACHMENTS_PER_REQUEST
  }
});

const contactPreferencesInputSchema = z.object({
  whatsappNumber: z.string().trim().max(40).nullable().optional(),
  alternativeEmail: z.string().trim().max(254).nullable().optional(),
  instagramProfile: z.string().trim().max(200).nullable().optional(),
  facebookProfile: z.string().trim().max(300).nullable().optional()
});

const createRequestSchema = z.object({
  category: z.enum(['EDUCATION', 'HEALTHCARE', 'ELECTRICITY', 'WATER', 'HOUSEHOLD', 'OTHER']),
  institutionName: z.string().trim().min(2).max(160),
  billReference: z.string().trim().min(2).max(100),
  billAmount: z.number().positive().max(10000000),
  outstandingAmount: z.number().positive().max(10000000),
  dueDate: z.number().int().positive(),
  description: z.string().trim().min(10).max(2000),
  city: z.string().trim().min(1).max(80),
  state: z.string().trim().min(1).max(80),
  publicVisibility: z.enum(['ANONYMOUS', 'FIRST_NAME_ONLY', 'PUBLIC_NAME']).default('FIRST_NAME_ONLY'),
  helperBillVisibility: z.boolean().optional().default(false),
  idempotencyKey: z.string().trim().min(8).max(128).optional(),
  contactPreferences: contactPreferencesInputSchema.optional()
}).refine((d) => d.outstandingAmount <= d.billAmount, {
  message: 'Outstanding amount cannot exceed total bill amount.',
  path: ['outstandingAmount']
});

const updateRequestSchema = z.object({
  institutionName: z.string().trim().min(2).max(160).optional(),
  outstandingAmount: z.number().positive().max(10000000).optional(),
  dueDate: z.number().int().positive().optional(),
  description: z.string().trim().min(10).max(2000).optional(),
  city: z.string().trim().min(1).max(80).optional(),
  state: z.string().trim().min(1).max(80).optional(),
  publicVisibility: z.enum(['ANONYMOUS', 'FIRST_NAME_ONLY', 'PUBLIC_NAME']).optional(),
  helperBillVisibility: z.boolean().optional(),
  contactPreferences: contactPreferencesInputSchema.optional()
});

const billVisibilityUpdateSchema = z.object({
  helperBillVisibility: z.boolean()
});

export const requestSchemas = {
  createRequestSchema,
  updateRequestSchema,
  billVisibilityUpdateSchema,
  contactPreferencesInputSchema
};

export const PUBLIC_ACTIVE_ASSISTANCE_STATUSES = new Set([
  'AVAILABLE',
  'CONTACT_REQUESTED',
  'CONNECTED',
  'ASSISTANCE_IN_PROGRESS',
  'HELP_REPORTED'
]);

const NON_EDITABLE_ASSISTANCE_STATUSES = new Set([
  'CLOSED',
  'REJECTED',
  'EXPIRED',
  'WITHDRAWN',
  'MUTUALLY_CONFIRMED',
  'DOCUMENTED'
]);

export function evaluateDocumentAccess({ requestRow, user, beneficiaryAccountStatus = null }) {
  if (!requestRow) {
    return {
      allowed: false,
      statusCode: 404,
      code: 'REQUEST_NOT_FOUND',
      message: 'Assistance request not found.'
    };
  }
  if (!user?.id) {
    return {
      allowed: false,
      statusCode: 401,
      code: 'AUTH_REQUIRED',
      message: 'Authentication is required to access bill documents.'
    };
  }
  if (user.is_admin) {
    if (!canAccessDocumentAsAdmin(user)) {
      return {
        allowed: false,
        statusCode: 403,
        code: 'ADMIN_FORBIDDEN',
        message: 'Your administrator role does not permit viewing private beneficiary bill documents.'
      };
    }
    return { allowed: true, role: 'ADMIN' };
  }
  if (requestRow.beneficiary_id === user.id) {
    return { allowed: true, role: 'OWNER' };
  }

  const accountStatus = beneficiaryAccountStatus ?? requestRow.beneficiary_account_status ?? 'ACTIVE';
  if (accountStatus !== 'ACTIVE') {
    return {
      allowed: false,
      statusCode: 404,
      code: 'REQUEST_NOT_FOUND',
      message: 'Assistance request not found.'
    };
  }
  if (requestRow.moderation_status !== 'APPROVED') {
    return {
      allowed: false,
      statusCode: 403,
      code: 'DOCUMENT_ACCESS_DENIED',
      message: 'Supporting bill documents are private while this request is awaiting moderation approval.'
    };
  }
  if (!PUBLIC_ACTIVE_ASSISTANCE_STATUSES.has(requestRow.assistance_status)) {
    return {
      allowed: false,
      statusCode: 403,
      code: 'DOCUMENT_ACCESS_DENIED',
      message: 'Supporting bill documents are closed to helpers for rejected, withdrawn, expired, or completed requests.'
    };
  }
  if (!requestRow.helper_bill_visibility) {
    return {
      allowed: false,
      statusCode: 403,
      code: 'BILL_VISIBILITY_DISABLED',
      message: 'The beneficiary has kept supporting bill documents private for this request.'
    };
  }
  return { allowed: true, role: 'HELPER' };
}

export function evaluateBillVisibilityUpdate({ requestRow, userId, nextVisibility }) {
  if (!requestRow) {
    return {
      allowed: false,
      statusCode: 404,
      code: 'REQUEST_NOT_FOUND',
      message: 'Assistance request not found.'
    };
  }
  if (!userId || requestRow.beneficiary_id !== userId) {
    return {
      allowed: false,
      statusCode: 403,
      code: 'FORBIDDEN',
      message: 'Only the request beneficiary can change helper bill visibility.'
    };
  }
  if (NON_EDITABLE_ASSISTANCE_STATUSES.has(requestRow.assistance_status) && nextVisibility === true) {
    return {
      allowed: false,
      statusCode: 400,
      code: 'NOT_EDITABLE',
      message: 'Helper bill visibility cannot be enabled on a closed or completed request.'
    };
  }
  return { allowed: true };
}

function setPrivateNoStoreHeaders(res) {
  res.setHeader('Cache-Control', 'private, no-store');
  res.setHeader('Pragma', 'no-cache');
  res.setHeader('Vary', 'Authorization');
}

const BASE_SELECT = `
  SELECT ar.*,
         u.display_name AS beneficiary_display_name,
         u.full_name AS beneficiary_full_name,
         u.account_status AS beneficiary_account_status,
         d.original_filename AS document_filename,
         (
           SELECT COUNT(*)::int
           FROM documents d2
           WHERE d2.request_id = ar.id OR (ar.document_id IS NOT NULL AND d2.id = ar.document_id)
         ) AS image_count
  FROM assistance_requests ar
  JOIN users u ON u.id = ar.beneficiary_id
  LEFT JOIN documents d ON d.id = ar.document_id
`;

function extractIdempotencyKey(req, bodyKey) {
  const headerVal = req.headers['idempotency-key'];
  const raw = typeof headerVal === 'string' && headerVal.trim() ? headerVal.trim() : bodyKey;
  if (!raw) return null;
  const cleaned = String(raw).trim().slice(0, 128);
  return cleaned.length >= 8 ? cleaned : null;
}

async function fetchRequestImages(requestId, fallbackDocumentId = null) {
  try {
    const rows = await query(
      `SELECT id, original_filename, mime_type, size_bytes, attachment_kind, pdf_page_count, sort_order, created_at
       FROM documents
       WHERE request_id = $1 OR ($2::uuid IS NOT NULL AND id = $2::uuid)
       ORDER BY sort_order ASC, created_at ASC`,
      [requestId, fallbackDocumentId]
    );
    return rows.rows;
  } catch (err) {
    if (err?.code === '42703') {
      const legacyRows = await query(
        `SELECT id, original_filename, mime_type, size_bytes, sort_order, created_at
         FROM documents
         WHERE request_id = $1 OR ($2::uuid IS NOT NULL AND id = $2::uuid)
         ORDER BY sort_order ASC, created_at ASC`,
        [requestId, fallbackDocumentId]
      );
      return legacyRows.rows;
    }
    throw err;
  }
}

router.get('/', optionalAuth, asyncHandler(async (req, res) => {
  const page = Math.max(1, Number(req.query.page || 1));
  const limit = Math.min(50, Math.max(1, Number(req.query.limit || 20)));
  const category = req.query.category ? String(req.query.category).toUpperCase() : null;
  const state = req.query.state ? String(req.query.state).trim() : null;
  const city = req.query.city ? String(req.query.city).trim() : null;
  const urgencyTier = req.query.urgencyTier ? String(req.query.urgencyTier).toUpperCase() : null;
  const search = req.query.q ? String(req.query.q).trim() : null;
  const mine = req.query.mine === 'true';

  const conditions = [];
  const params = [];

  if (mine) {
    if (!req.user) {
      throw new AppError(401, 'AUTH_REQUIRED', 'Sign in to view your submitted requests.');
    }
    params.push(req.user.id);
    conditions.push(`ar.beneficiary_id = $${params.length}`);
  } else {
    // Public discovery feed strictly returns human-approved active requests only
    conditions.push(`ar.moderation_status = 'APPROVED'`);
    conditions.push(`ar.assistance_status IN ('AVAILABLE', 'CONTACT_REQUESTED', 'CONNECTED', 'ASSISTANCE_IN_PROGRESS', 'HELP_REPORTED')`);
    conditions.push(`u.account_status = 'ACTIVE'`);
  }

  if (category && category !== 'ALL') {
    params.push(category);
    conditions.push(`ar.category = $${params.length}`);
  }
  if (state) {
    params.push(state);
    conditions.push(`LOWER(ar.state) = LOWER($${params.length})`);
  }
  if (city) {
    params.push(city);
    conditions.push(`LOWER(ar.city) = LOWER($${params.length})`);
  }
  if (search) {
    params.push(`%${search}%`);
    conditions.push(`(ar.institution_name ILIKE $${params.length} OR ar.description ILIKE $${params.length} OR ar.city ILIKE $${params.length})`);
  }

  const whereSql = conditions.length > 0 ? `WHERE ${conditions.join(' AND ')}` : '';
  const result = await query(`${BASE_SELECT} ${whereSql} ORDER BY ar.created_at DESC LIMIT 500`, params);

  const nowMs = Date.now();
  let ranked = sortRequestsByAuthoritativeUrgency(result.rows, nowMs);
  if (urgencyTier && urgencyTier !== 'ALL') {
    ranked = ranked.filter((r) => r.urgency_tier === urgencyTier);
  }

  const total = ranked.length;
  const offset = (page - 1) * limit;
  const pageItems = ranked
    .slice(offset, offset + limit)
    .map((row) =>
      formatAssistanceRequest(row, {
        viewerId: req.user?.id || null,
        viewerIsAdmin: Boolean(req.user?.is_admin),
        nowMs
      })
    );

  res.json({
    items: pageItems,
    page,
    limit,
    total,
    hasMore: offset + limit < total
  });
}));

router.post(
  '/',
  requireAuth,
  requestSubmitIpLimiter,
  requestSubmitAccountLimiter,
  asyncHandler(async (req, res) => {
    const input = createRequestSchema.parse(req.body);
    const idempotencyKey = extractIdempotencyKey(req, input.idempotencyKey);

    // Safe retry protection: return existing request if the same user retries with the same Idempotency-Key
    if (idempotencyKey) {
      const existingByKey = await query(
        `${BASE_SELECT} WHERE ar.beneficiary_id = $1 AND ar.idempotency_key = $2 LIMIT 1`,
        [req.user.id, idempotencyKey]
      );
      if (existingByKey.rows[0]) {
        const existingImages = await fetchRequestImages(existingByKey.rows[0].id, existingByKey.rows[0].document_id);
        return res.status(200).json({
          request: formatAssistanceRequest(existingByKey.rows[0], {
            viewerId: req.user.id,
            viewerIsAdmin: Boolean(req.user.is_admin),
            images: existingImages
          }),
          idempotentReplay: true
        });
      }
    }

    const dueValidation = validateDueDateBounds(input.dueDate);
    if (!dueValidation.valid) {
      throw new AppError(400, dueValidation.code, dueValidation.message);
    }
    const dueDate = new Date(dueValidation.dueMs);

    const calc = calculateUrgencyRanking({
      dueDate,
      billAmount: input.billAmount,
      amountConfirmedSoFar: 0,
      verificationStatus: 'SUBMITTED',
      createdAt: new Date()
    });

    // Validate and normalize beneficiary private contact preferences before DB transaction
    const normalizedContactPrefs =
      input.contactPreferences !== undefined
        ? validateAndNormalizeContactPreferences(input.contactPreferences, {
            requireAtLeastOnePrimary: true
          })
        : null;

    try {
      // Newly created requests ALWAYS enter PENDING_REVIEW / UNDER_REVIEW and remain private until human approval
      const createdRequestId = await withTransaction(async (client) => {
        const inserted = await client.query(
          `INSERT INTO assistance_requests (
             beneficiary_id, category, institution_name, bill_reference,
             bill_amount, outstanding_amount, due_date, description,
             city, state, public_visibility, helper_bill_visibility,
             helper_bill_visibility_updated_at, moderation_status,
             verification_status, assistance_status,
             urgency_tier, urgency_score, idempotency_key
           )
           VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, CASE WHEN $12 THEN NOW() ELSE NULL END, 'PENDING_REVIEW', 'SUBMITTED', 'UNDER_REVIEW', $13, $14, $15)
           RETURNING id`,
          [
            req.user.id,
            input.category,
            input.institutionName,
            input.billReference,
            input.billAmount,
            input.outstandingAmount,
            dueDate,
            input.description,
            input.city,
            input.state,
            input.publicVisibility,
            Boolean(input.helperBillVisibility),
            calc.urgencyTier,
            calc.urgencyScore,
            idempotencyKey
          ]
        );
        const newId = inserted.rows[0].id;

        if (normalizedContactPrefs) {
          await client.query(
            `INSERT INTO request_contact_preferences (
               request_id, beneficiary_id, whatsapp_number, alternative_email, instagram_url, facebook_url
             )
             VALUES ($1, $2, $3, $4, $5, $6)`,
            [
              newId,
              req.user.id,
              normalizedContactPrefs.whatsappNumber,
              normalizedContactPrefs.alternativeEmail,
              normalizedContactPrefs.instagramUrl,
              normalizedContactPrefs.facebookUrl
            ]
          );
        }
        return newId;
      });

      const fullRow = await query(`${BASE_SELECT} WHERE ar.id = $1`, [createdRequestId]);
      await recordAuditEvent({
        actorId: req.user.id,
        actorRole: 'USER',
        eventType: 'REQUEST_CREATED_PENDING_REVIEW',
        targetType: 'assistance_request',
        targetId: createdRequestId,
        // Never log raw contact values — log only configured channel names
        metadata: {
          category: input.category,
          urgencyTier: calc.urgencyTier,
          moderationStatus: 'PENDING_REVIEW',
          configuredContactChannels: normalizedContactPrefs
            ? extractAvailableChannels(normalizedContactPrefs)
            : []
        },
        ipAddress: req.ip
      });

      res.status(201).json({
        request: formatAssistanceRequest(fullRow.rows[0], {
          viewerId: req.user.id,
          viewerIsAdmin: Boolean(req.user.is_admin),
          images: []
        })
      });
    } catch (err) {
      if (err?.code === '23505') {
        if (idempotencyKey && String(err?.constraint || '').includes('idempotency')) {
          const existingByKey = await query(
            `${BASE_SELECT} WHERE ar.beneficiary_id = $1 AND ar.idempotency_key = $2 LIMIT 1`,
            [req.user.id, idempotencyKey]
          );
          if (existingByKey.rows[0]) {
            const existingImages = await fetchRequestImages(existingByKey.rows[0].id, existingByKey.rows[0].document_id);
            return res.status(200).json({
              request: formatAssistanceRequest(existingByKey.rows[0], {
                viewerId: req.user.id,
                viewerIsAdmin: Boolean(req.user.is_admin),
                images: existingImages
              }),
              idempotentReplay: true
            });
          }
        }
        throw new AppError(
          409,
          'DUPLICATE_ACTIVE_BILL',
          'You already have an active assistance request for this institution and bill reference.'
        );
      }
      throw err;
    }
  })
);

router.get('/:id', optionalAuth, asyncHandler(async (req, res) => {
  const result = await query(`${BASE_SELECT} WHERE ar.id = $1`, [req.params.id]);
  const row = result.rows[0];
  if (!row) {
    throw new AppError(404, 'REQUEST_NOT_FOUND', 'Assistance request not found.');
  }
  const isOwnerOrAdmin = Boolean(req.user && (req.user.id === row.beneficiary_id || req.user.is_admin));
  const hiddenPublicStatuses = new Set(['DRAFT', 'SUBMITTED', 'UNDER_REVIEW', 'REJECTED', 'WITHDRAWN']);
  if (
    !isOwnerOrAdmin &&
    (row.moderation_status !== 'APPROVED' ||
      row.beneficiary_account_status !== 'ACTIVE' ||
      hiddenPublicStatuses.has(row.assistance_status))
  ) {
    throw new AppError(404, 'REQUEST_NOT_FOUND', 'Assistance request not found.');
  }

  const helperDocAccess = req.user
    ? evaluateDocumentAccess({ requestRow: row, user: req.user })
    : { allowed: false };
  const images =
    isOwnerOrAdmin || helperDocAccess.allowed
      ? await fetchRequestImages(row.id, row.document_id)
      : [];
  res.json({
    request: formatAssistanceRequest(row, {
      viewerId: req.user?.id || null,
      viewerIsAdmin: Boolean(req.user?.is_admin),
      images,
      includeAuthorizedHelperImages: Boolean(helperDocAccess.allowed && !isOwnerOrAdmin)
    })
  });
}));

router.get('/:id/moderation-history', requireAuth, asyncHandler(async (req, res) => {
  setPrivateNoStoreHeaders(res);
  const reqRes = await query(
    `SELECT id, beneficiary_id FROM assistance_requests WHERE id = $1`,
    [req.params.id]
  );
  const requestRow = reqRes.rows[0];
  if (!requestRow) {
    throw new AppError(404, 'REQUEST_NOT_FOUND', 'Assistance request not found.');
  }
  const isAdmin = Boolean(req.user.is_admin);
  if (requestRow.beneficiary_id !== req.user.id && !isAdmin) {
    throw new AppError(
      403,
      'FORBIDDEN',
      'Moderation history is only visible to the request owner or authorized administrators.'
    );
  }

  let rows;
  try {
    rows = await query(
      `SELECT rmd.id, rmd.request_id, rmd.admin_id, u.display_name AS admin_name,
              rmd.previous_status, rmd.decision, rmd.note, rmd.created_at
       FROM request_moderation_decisions rmd
       LEFT JOIN users u ON u.id = rmd.admin_id
       WHERE rmd.request_id = $1
       ORDER BY rmd.created_at DESC
       LIMIT 50`,
      [req.params.id]
    );
  } catch {
    return res.json({ items: [] });
  }

  res.json({
    items: rows.rows.map((r) => ({
      id: r.id,
      requestId: r.request_id,
      adminId: isAdmin ? r.admin_id : null,
      adminName: isAdmin ? r.admin_name || 'Moderator' : 'Shyaam Moderator',
      previousStatus: r.previous_status,
      decision: r.decision,
      note: r.note || null,
      createdAt: new Date(r.created_at).getTime()
    }))
  });
}));

router.patch('/:id', requireAuth, asyncHandler(async (req, res) => {
  const input = updateRequestSchema.parse(req.body);
  const existing = await query(`SELECT * FROM assistance_requests WHERE id = $1`, [req.params.id]);
  const row = existing.rows[0];
  if (!row) throw new AppError(404, 'REQUEST_NOT_FOUND', 'Assistance request not found.');
  if (row.beneficiary_id !== req.user.id) {
    throw new AppError(403, 'FORBIDDEN', 'You can only edit your own assistance requests.');
  }
  if (NON_EDITABLE_ASSISTANCE_STATUSES.has(row.assistance_status)) {
    throw new AppError(400, 'NOT_EDITABLE', 'Closed or completed requests cannot be edited.');
  }

  const nextOutstanding = input.outstandingAmount ?? Number(row.outstanding_amount);
  if (nextOutstanding > Number(row.bill_amount)) {
    throw new AppError(400, 'INVALID_AMOUNT', 'Outstanding amount cannot exceed total bill amount.');
  }

  let nextDue = new Date(row.due_date);
  if (input.dueDate !== undefined) {
    const dueValidation = validateDueDateBounds(input.dueDate);
    if (!dueValidation.valid) {
      throw new AppError(400, dueValidation.code, dueValidation.message);
    }
    const dueEditCheck = canModifyDueDate(row, dueValidation.dueMs);
    if (!dueEditCheck.allowed) {
      throw new AppError(400, dueEditCheck.code, dueEditCheck.message);
    }
    nextDue = new Date(dueValidation.dueMs);
  }

  // Re-submit for human review if request was NEEDS_CHANGES or if critical bill facts changed after approval
  const criticalFactChanged =
    (input.institutionName !== undefined && input.institutionName !== row.institution_name) ||
    (input.outstandingAmount !== undefined && input.outstandingAmount !== Number(row.outstanding_amount)) ||
    (input.dueDate !== undefined && nextDue.getTime() !== new Date(row.due_date).getTime());

  const requiresReModeration =
    row.moderation_status === 'NEEDS_CHANGES' ||
    (row.moderation_status === 'APPROVED' && criticalFactChanged);

  const nextModerationStatus = requiresReModeration ? 'PENDING_REVIEW' : row.moderation_status;
  const nextVerificationStatus = requiresReModeration ? 'UNDER_REVIEW' : row.verification_status;
  const nextAssistanceStatus = requiresReModeration ? 'UNDER_REVIEW' : row.assistance_status;
  const nextModerationNote = requiresReModeration ? null : row.moderation_note;

  const calc = calculateUrgencyRanking({
    ...row,
    due_date: nextDue,
    verification_status: nextVerificationStatus
  });

  const normalizedContactPrefs =
    input.contactPreferences !== undefined
      ? validateAndNormalizeContactPreferences(input.contactPreferences, {
          requireAtLeastOnePrimary: true
        })
      : null;

  await withTransaction(async (client) => {
    await client.query(
      `UPDATE assistance_requests
       SET institution_name = COALESCE($1, institution_name),
           outstanding_amount = COALESCE($2, outstanding_amount),
           due_date = $3,
           description = COALESCE($4, description),
           city = COALESCE($5, city),
           state = COALESCE($6, state),
           public_visibility = COALESCE($7, public_visibility),
           helper_bill_visibility = COALESCE($8, helper_bill_visibility),
           helper_bill_visibility_updated_at = CASE
             WHEN $8::boolean IS NOT NULL AND $8::boolean IS DISTINCT FROM helper_bill_visibility THEN NOW()
             ELSE helper_bill_visibility_updated_at
           END,
           moderation_status = $9,
           moderation_note = $10,
           verification_status = $11,
           assistance_status = $12,
           urgency_tier = $13,
           urgency_score = $14,
           updated_at = NOW()
       WHERE id = $15`,
      [
        input.institutionName ?? null,
        input.outstandingAmount ?? null,
        nextDue,
        input.description ?? null,
        input.city ?? null,
        input.state ?? null,
        input.publicVisibility ?? null,
        input.helperBillVisibility ?? null,
        nextModerationStatus,
        nextModerationNote,
        nextVerificationStatus,
        nextAssistanceStatus,
        calc.urgencyTier,
        calc.urgencyScore,
        row.id
      ]
    );

    if (normalizedContactPrefs) {
      await client.query(
        `INSERT INTO request_contact_preferences (
           request_id, beneficiary_id, whatsapp_number, alternative_email, instagram_url, facebook_url
         )
         VALUES ($1, $2, $3, $4, $5, $6)
         ON CONFLICT (request_id)
         DO UPDATE SET whatsapp_number = EXCLUDED.whatsapp_number,
                       alternative_email = EXCLUDED.alternative_email,
                       instagram_url = EXCLUDED.instagram_url,
                       facebook_url = EXCLUDED.facebook_url,
                       updated_at = NOW()`,
        [
          row.id,
          req.user.id,
          normalizedContactPrefs.whatsappNumber,
          normalizedContactPrefs.alternativeEmail,
          normalizedContactPrefs.instagramUrl,
          normalizedContactPrefs.facebookUrl
        ]
      );
    }
  });

  const refreshed = await query(`${BASE_SELECT} WHERE ar.id = $1`, [row.id]);
  const images = await fetchRequestImages(row.id, refreshed.rows[0].document_id);
  res.json({
    request: formatAssistanceRequest(refreshed.rows[0], {
      viewerId: req.user.id,
      viewerIsAdmin: Boolean(req.user.is_admin),
      images
    })
  });
}));

/**
 * Strictly owner-only endpoint to inspect private contact preferences saved for a beneficiary's own request.
 * Never accessible to public viewers, helpers, or administrators by default.
 */
router.get('/:id/contact-preferences', requireAuth, asyncHandler(async (req, res) => {
  const reqRes = await query(
    `SELECT id, beneficiary_id FROM assistance_requests WHERE id = $1`,
    [req.params.id]
  );
  const requestRow = reqRes.rows[0];
  if (!requestRow) {
    throw new AppError(404, 'REQUEST_NOT_FOUND', 'Assistance request not found.');
  }
  if (requestRow.beneficiary_id !== req.user.id) {
    throw new AppError(
      403,
      'FORBIDDEN',
      'Private contact preferences can only be accessed by the request owner.'
    );
  }

  const prefRes = await query(
    `SELECT request_id, whatsapp_number, alternative_email, instagram_url, facebook_url, updated_at
     FROM request_contact_preferences
     WHERE request_id = $1`,
    [requestRow.id]
  );

  res.json({
    contactPreferences: formatPrivateContactPreferences(prefRes.rows[0] || null)
  });
}));

router.post('/:id/close', requireAuth, asyncHandler(async (req, res) => {
  const status = req.body?.status === 'WITHDRAWN' ? 'WITHDRAWN' : 'CLOSED';
  const existing = await query(`SELECT * FROM assistance_requests WHERE id = $1`, [req.params.id]);
  const row = existing.rows[0];
  if (!row) throw new AppError(404, 'REQUEST_NOT_FOUND', 'Assistance request not found.');
  if (row.beneficiary_id !== req.user.id && !req.user.is_admin) {
    throw new AppError(403, 'FORBIDDEN', 'Only the request owner can close or withdraw this request.');
  }

  await query(
    `UPDATE assistance_requests SET assistance_status = $1, updated_at = NOW() WHERE id = $2`,
    [status, row.id]
  );
  await recordAuditEvent({
    actorId: req.user.id,
    actorRole: req.user.is_admin ? 'ADMIN' : 'USER',
    eventType: `REQUEST_${status}`,
    targetType: 'assistance_request',
    targetId: row.id,
    ipAddress: req.ip
  });

  const refreshed = await query(`${BASE_SELECT} WHERE ar.id = $1`, [row.id]);
  const images = await fetchRequestImages(row.id, refreshed.rows[0].document_id);
  res.json({
    request: formatAssistanceRequest(refreshed.rows[0], {
      viewerId: req.user.id,
      viewerIsAdmin: Boolean(req.user.is_admin),
      images
    })
  });
}));

export function evaluateAttachmentQuota({
  existingDocs = [],
  incomingAttachments = [],
  maxTotal = MAX_ATTACHMENTS_PER_REQUEST,
  maxImages = MAX_IMAGES_PER_REQUEST,
  maxPdfs = MAX_PDFS_PER_REQUEST
}) {
  const countKind = (item) => {
    const kind = String(item.attachmentKind || item.attachment_kind || '').toUpperCase();
    if (kind === 'PDF') return 'PDF';
    if (kind === 'IMAGE') return 'IMAGE';
    const mime = String(item.mimeType || item.mime_type || '').toLowerCase();
    return mime === 'application/pdf' ? 'PDF' : 'IMAGE';
  };

  const existingImages = existingDocs.filter((d) => countKind(d) === 'IMAGE').length;
  const existingPdfs = existingDocs.filter((d) => countKind(d) === 'PDF').length;
  const existingTotal = existingDocs.length;

  const incomingImages = incomingAttachments.filter((d) => countKind(d) === 'IMAGE').length;
  const incomingPdfs = incomingAttachments.filter((d) => countKind(d) === 'PDF').length;
  const incomingTotal = incomingAttachments.length;

  if (existingTotal + incomingTotal > maxTotal) {
    const remaining = Math.max(0, maxTotal - existingTotal);
    throw new AppError(
      400,
      'ATTACHMENT_LIMIT_EXCEEDED',
      `A maximum of ${maxTotal} attachments (up to ${maxImages} images and ${maxPdfs} PDF) is allowed per request (${remaining} slot${remaining === 1 ? '' : 's'} remaining).`
    );
  }
  if (existingImages + incomingImages > maxImages) {
    const remainingImages = Math.max(0, maxImages - existingImages);
    throw new AppError(
      400,
      'IMAGE_LIMIT_EXCEEDED',
      `You can attach up to ${maxImages} bill images per request (${remainingImages} image slot${remainingImages === 1 ? '' : 's'} remaining).`
    );
  }
  if (existingPdfs + incomingPdfs > maxPdfs) {
    throw new AppError(
      400,
      'PDF_LIMIT_EXCEEDED',
      `You can attach at most ${maxPdfs} PDF bill document per request.`
    );
  }
}

export async function handleAttachmentUploads({
  req,
  files,
  config = env,
  runInTransaction = withTransaction,
  assertEnabledFn = assertUploadsEnabled,
  validateFn = validateAndProcessAttachment,
  storeFn = storePrivateDocument,
  deleteFn = deletePrivateDocument,
  auditFn = recordAuditEvent
}) {
  assertEnabledFn(config);
  if (!Array.isArray(files) || files.length === 0) {
    throw new AppError(
      400,
      'FILE_REQUIRED',
      'Please select at least one JPEG, PNG, or WebP bill image or a PDF bill document.'
    );
  }

  const maxTotal = Math.min(MAX_ATTACHMENTS_PER_REQUEST, config.maxAttachmentsPerRequest || MAX_ATTACHMENTS_PER_REQUEST);
  const maxImages = Math.min(MAX_IMAGES_PER_REQUEST, config.maxImagesPerRequest || MAX_IMAGES_PER_REQUEST);
  const maxPdfs = Math.min(MAX_PDFS_PER_REQUEST, config.maxPdfsPerRequest || MAX_PDFS_PER_REQUEST);

  if (files.length > maxTotal) {
    throw new AppError(
      400,
      'ATTACHMENT_LIMIT_EXCEEDED',
      `A maximum of ${maxTotal} attachments (up to ${maxImages} images and ${maxPdfs} PDF) can be attached per request.`
    );
  }

  // Validate and process every file up front (magic bytes, <= 5 MB, EXIF strip, PDF 1..10 pages)
  const processedFiles = [];
  for (const file of files) {
    processedFiles.push(await validateFn(file.buffer, file.originalname, config));
  }

  // Reject batch-level quota violations before opening a DB lock or uploading assets
  evaluateAttachmentQuota({
    existingDocs: [],
    incomingAttachments: processedFiles,
    maxTotal,
    maxImages,
    maxPdfs
  });

  const storedFiles = [];
  let insertedDocs;
  try {
    insertedDocs = await runInTransaction(async (client) => {
      const lockRes = await client.query(
        `SELECT id, beneficiary_id, assistance_status, moderation_status, document_id
         FROM assistance_requests
         WHERE id = $1
         FOR UPDATE`,
        [req.params.id]
      );
      const row = lockRes.rows[0];
      if (!row) throw new AppError(404, 'REQUEST_NOT_FOUND', 'Assistance request not found.');
      if (row.beneficiary_id !== req.user.id) {
        throw new AppError(403, 'FORBIDDEN', 'You can only upload bill attachments to your own assistance requests.');
      }
      if (NON_EDITABLE_ASSISTANCE_STATUSES.has(row.assistance_status)) {
        throw new AppError(400, 'NOT_EDITABLE', 'Cannot attach bill documents to a closed or completed request.');
      }

      const existingRes = await client.query(
        `SELECT id, attachment_kind, mime_type
         FROM documents
         WHERE request_id = $1 OR ($2::uuid IS NOT NULL AND id = $2::uuid)
         FOR UPDATE`,
        [row.id, row.document_id]
      );
      const existingDocs = existingRes.rows;

      evaluateAttachmentQuota({
        existingDocs,
        incomingAttachments: processedFiles,
        maxTotal,
        maxImages,
        maxPdfs
      });

      const created = [];
      for (let i = 0; i < files.length; i += 1) {
        const file = files[i];
        const stored = await storeFn({
          ownerId: req.user.id,
          buffer: file.buffer,
          originalFilename: file.originalname,
          config
        });
        storedFiles.push(stored);

        const docInsert = await client.query(
          `INSERT INTO documents (
             owner_id, request_id, sort_order, storage_provider, storage_key,
             original_filename, mime_type, size_bytes, sha256_checksum,
             attachment_kind, cloudinary_resource_type, cloudinary_delivery_type,
             cloudinary_format, cloudinary_master_key, cloudinary_display_key,
             cloudinary_thumbnail_key, pdf_page_count, width, height, metadata_stripped
           )
           VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13, $14, $15, $16, $17, $18, $19, $20)
           RETURNING id, original_filename, mime_type, size_bytes, attachment_kind, pdf_page_count, created_at`,
          [
            req.user.id,
            row.id,
            existingDocs.length + i,
            stored.storageProvider,
            stored.storageKey,
            stored.sanitizedFilename,
            stored.mimeType,
            stored.sizeBytes,
            stored.sha256Checksum,
            stored.attachmentKind,
            stored.cloudinaryResourceType || null,
            stored.cloudinaryDeliveryType || null,
            stored.cloudinaryFormat || null,
            stored.cloudinaryMasterKey || null,
            stored.cloudinaryDisplayKey || null,
            stored.cloudinaryThumbnailKey || null,
            stored.pdfPageCount ?? null,
            stored.width ?? null,
            stored.height ?? null,
            Boolean(stored.metadataStripped)
          ]
        );
        created.push(docInsert.rows[0]);
      }

      const shouldResetModeration =
        row.moderation_status === 'APPROVED' || row.moderation_status === 'NEEDS_CHANGES';
      await client.query(
        `UPDATE assistance_requests
         SET document_id = COALESCE(document_id, $1),
             moderation_status = CASE WHEN $2 THEN 'PENDING_REVIEW' ELSE moderation_status END,
             moderation_note = CASE WHEN $2 THEN NULL ELSE moderation_note END,
             assistance_status = CASE WHEN $2 THEN 'UNDER_REVIEW' ELSE assistance_status END,
             verification_status = CASE
               WHEN verification_status = 'REJECTED' THEN 'SUBMITTED'
               WHEN $2 THEN 'UNDER_REVIEW'
               ELSE verification_status
             END,
             updated_at = NOW()
         WHERE id = $3`,
        [created[0].id, shouldResetModeration, row.id]
      );

      return created;
    });
  } catch (err) {
    // Roll back any private storage assets uploaded before transaction failure/rollback
    await Promise.all(storedFiles.map((f) => deleteFn(f, { config })));
    if (err?.code === '23505' && String(err?.constraint || '').includes('one_pdf')) {
      throw new AppError(400, 'PDF_LIMIT_EXCEEDED', `You can attach at most ${maxPdfs} PDF bill document per request.`);
    }
    throw err;
  }

  try {
    await auditFn({
      actorId: req.user.id,
      actorRole: 'USER',
      eventType: 'REQUEST_IMAGES_UPLOADED',
      targetType: 'assistance_request',
      targetId: req.params.id,
      metadata: {
        uploadedCount: insertedDocs.length,
        attachmentKinds: insertedDocs.map((d) => d.attachment_kind || 'IMAGE')
      },
      ipAddress: req.ip
    });
  } catch {
    // Audit failure must never delete already-committed documents or storage assets
  }

  return insertedDocs.map((doc) => ({
    id: doc.id,
    filename: doc.original_filename,
    mimeType: doc.mime_type,
    sizeBytes: doc.size_bytes,
    attachmentKind: doc.attachment_kind || (doc.mime_type === 'application/pdf' ? 'PDF' : 'IMAGE'),
    pdfPageCount: doc.pdf_page_count ?? null,
    uploadedAt: new Date(doc.created_at).getTime()
  }));
}

router.post(
  '/:id/images',
  uploadRateLimiter,
  requireUploadsEnabled,
  requireAuth,
  uploadAccountLimiter,
  upload.array('images', MAX_ATTACHMENTS_PER_REQUEST),
  asyncHandler(async (req, res) => {
    const images = await handleAttachmentUploads({ req, files: req.files || [] });
    res.status(201).json({
      images,
      document: images[0] || null
    });
  })
);

// Backward-compatible single-attachment upload alias enforcing the same image/PDF & 4-file quota rules
router.post(
  '/:id/document',
  uploadRateLimiter,
  requireUploadsEnabled,
  requireAuth,
  uploadAccountLimiter,
  upload.single('document'),
  asyncHandler(async (req, res) => {
    const images = await handleAttachmentUploads({ req, files: req.file ? [req.file] : [] });
    res.status(201).json({
      document: images[0],
      images
    });
  })
);

router.get('/:id/bill-visibility', requireAuth, asyncHandler(async (req, res) => {
  setPrivateNoStoreHeaders(res);
  const reqRes = await query(
    `SELECT id, beneficiary_id, moderation_status, assistance_status,
            helper_bill_visibility, helper_bill_visibility_updated_at
     FROM assistance_requests
     WHERE id = $1`,
    [req.params.id]
  );
  const row = reqRes.rows[0];
  if (!row) {
    throw new AppError(404, 'REQUEST_NOT_FOUND', 'Assistance request not found.');
  }
  if (!req.user.is_admin && row.beneficiary_id !== req.user.id) {
    throw new AppError(403, 'FORBIDDEN', 'Only the request beneficiary or an authorized moderator may inspect bill visibility preferences.');
  }

  const helpersCanCurrentlyView = Boolean(
    row.helper_bill_visibility &&
      row.moderation_status === 'APPROVED' &&
      PUBLIC_ACTIVE_ASSISTANCE_STATUSES.has(row.assistance_status)
  );

  res.json({
    requestId: row.id,
    helperBillVisibility: Boolean(row.helper_bill_visibility),
    moderationStatus: row.moderation_status,
    assistanceStatus: row.assistance_status,
    helpersCanCurrentlyView,
    updatedAt: row.helper_bill_visibility_updated_at
      ? new Date(row.helper_bill_visibility_updated_at).getTime()
      : null
  });
}));

router.patch('/:id/bill-visibility', requireAuth, asyncHandler(async (req, res) => {
  setPrivateNoStoreHeaders(res);
  const input = billVisibilityUpdateSchema.parse(req.body);

  const existing = await query(
    `SELECT id, beneficiary_id, moderation_status, assistance_status,
            helper_bill_visibility, helper_bill_visibility_updated_at
     FROM assistance_requests
     WHERE id = $1`,
    [req.params.id]
  );
  const row = existing.rows[0];
  const check = evaluateBillVisibilityUpdate({
    requestRow: row,
    userId: req.user.id,
    nextVisibility: input.helperBillVisibility
  });
  if (!check.allowed) {
    throw new AppError(check.statusCode, check.code, check.message);
  }

  // Updating helper_bill_visibility NEVER deletes stored documents or resets moderation approval.
  const updated = await query(
    `UPDATE assistance_requests
     SET helper_bill_visibility = $1,
         helper_bill_visibility_updated_at = NOW(),
         updated_at = NOW()
     WHERE id = $2
     RETURNING id, moderation_status, assistance_status, helper_bill_visibility, helper_bill_visibility_updated_at`,
    [input.helperBillVisibility, row.id]
  );
  const updatedRow = updated.rows[0];

  await recordAuditEvent({
    actorId: req.user.id,
    actorRole: 'USER',
    eventType: 'REQUEST_BILL_VISIBILITY_UPDATED',
    targetType: 'assistance_request',
    targetId: row.id,
    metadata: {
      helperBillVisibility: Boolean(updatedRow.helper_bill_visibility),
      moderationStatus: updatedRow.moderation_status
    },
    ipAddress: req.ip
  });

  const helpersCanCurrentlyView = Boolean(
    updatedRow.helper_bill_visibility &&
      updatedRow.moderation_status === 'APPROVED' &&
      PUBLIC_ACTIVE_ASSISTANCE_STATUSES.has(updatedRow.assistance_status)
  );

  res.json({
    requestId: updatedRow.id,
    helperBillVisibility: Boolean(updatedRow.helper_bill_visibility),
    moderationStatus: updatedRow.moderation_status,
    assistanceStatus: updatedRow.assistance_status,
    helpersCanCurrentlyView,
    updatedAt: updatedRow.helper_bill_visibility_updated_at
      ? new Date(updatedRow.helper_bill_visibility_updated_at).getTime()
      : Date.now()
  });
}));

router.get('/:id/images', requireAuth, asyncHandler(async (req, res) => {
  setPrivateNoStoreHeaders(res);
  const reqRes = await query(
    `SELECT ar.id, ar.beneficiary_id, ar.document_id, ar.moderation_status,
            ar.assistance_status, ar.helper_bill_visibility,
            u.account_status AS beneficiary_account_status
     FROM assistance_requests ar
     JOIN users u ON u.id = ar.beneficiary_id
     WHERE ar.id = $1`,
    [req.params.id]
  );
  const row = reqRes.rows[0];
  const access = evaluateDocumentAccess({ requestRow: row, user: req.user });
  if (!access.allowed) {
    throw new AppError(access.statusCode, access.code, access.message);
  }
  const images = await fetchRequestImages(row.id, row.document_id);
  res.json({
    images: images.map((img) => ({
      id: img.id,
      filename: img.original_filename,
      mimeType: img.mime_type,
      sizeBytes: img.size_bytes,
      attachmentKind: img.attachment_kind || (img.mime_type === 'application/pdf' ? 'PDF' : 'IMAGE'),
      pdfPageCount: img.pdf_page_count ?? null,
      uploadedAt: new Date(img.created_at).getTime()
    }))
  });
}));

async function streamPrivateImage({ req, res, row }) {
  setPrivateNoStoreHeaders(res);
  const access = evaluateDocumentAccess({ requestRow: row, user: req.user });
  if (!access.allowed) {
    throw new AppError(access.statusCode, access.code, access.message);
  }

  const requestedVariant = String(req.query?.variant || 'display').toLowerCase();
  const variant = ['display', 'thumbnail', 'master'].includes(requestedVariant) ? requestedVariant : 'display';

  const { buffer, mimeType } = await readPrivateDocument({
    storageProvider: row.storage_provider,
    storageKey: row.storage_key,
    attachmentKind: row.attachment_kind,
    mimeType: row.mime_type,
    cloudinaryResourceType: row.cloudinary_resource_type,
    cloudinaryDeliveryType: row.cloudinary_delivery_type,
    cloudinaryFormat: row.cloudinary_format,
    cloudinaryMasterKey: row.cloudinary_master_key,
    cloudinaryDisplayKey: row.cloudinary_display_key,
    cloudinaryThumbnailKey: row.cloudinary_thumbnail_key,
    variant
  });

  const safeFilename = String(row.original_filename || 'bill.jpg').replace(/[^a-zA-Z0-9._-]/g, '_');
  res.setHeader('Content-Type', mimeType || row.mime_type);
  res.setHeader('Content-Disposition', `inline; filename="${safeFilename}"`);
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.send(buffer);
}

router.get('/:id/images/:imageId', requireAuth, asyncHandler(async (req, res) => {
  setPrivateNoStoreHeaders(res);
  const result = await query(
    `SELECT ar.id AS request_id, ar.beneficiary_id, ar.moderation_status, ar.assistance_status,
            ar.helper_bill_visibility, u.account_status AS beneficiary_account_status,
            d.id AS document_id, d.storage_provider, d.storage_key, d.original_filename, d.mime_type,
            d.attachment_kind, d.cloudinary_resource_type, d.cloudinary_delivery_type,
            d.cloudinary_format, d.cloudinary_master_key, d.cloudinary_display_key, d.cloudinary_thumbnail_key
     FROM assistance_requests ar
     JOIN users u ON u.id = ar.beneficiary_id
     JOIN documents d ON (d.request_id = ar.id OR d.id = ar.document_id)
     WHERE ar.id = $1 AND d.id = $2
     LIMIT 1`,
    [req.params.id, req.params.imageId]
  );
  const row = result.rows[0];
  if (!row) {
    // Distinguish request-level authorization failure vs missing document ID without leaking docs
    const reqCheck = await query(
      `SELECT ar.id, ar.beneficiary_id, ar.moderation_status, ar.assistance_status,
              ar.helper_bill_visibility, u.account_status AS beneficiary_account_status
       FROM assistance_requests ar
       JOIN users u ON u.id = ar.beneficiary_id
       WHERE ar.id = $1`,
      [req.params.id]
    );
    const access = evaluateDocumentAccess({ requestRow: reqCheck.rows[0], user: req.user });
    if (!access.allowed) {
      throw new AppError(access.statusCode, access.code, access.message);
    }
    throw new AppError(404, 'DOCUMENT_NOT_FOUND', 'Requested bill document was not found.');
  }
  await streamPrivateImage({ req, res, row });
}));

router.get('/:id/document', requireAuth, asyncHandler(async (req, res) => {
  setPrivateNoStoreHeaders(res);
  const result = await query(
    `SELECT ar.id AS request_id, ar.beneficiary_id, ar.moderation_status, ar.assistance_status,
            ar.helper_bill_visibility, u.account_status AS beneficiary_account_status,
            d.id AS document_id, d.storage_provider, d.storage_key, d.original_filename, d.mime_type,
            d.attachment_kind, d.cloudinary_resource_type, d.cloudinary_delivery_type,
            d.cloudinary_format, d.cloudinary_master_key, d.cloudinary_display_key, d.cloudinary_thumbnail_key
     FROM assistance_requests ar
     JOIN users u ON u.id = ar.beneficiary_id
     JOIN documents d ON (d.id = ar.document_id OR d.request_id = ar.id)
     WHERE ar.id = $1
     ORDER BY d.sort_order ASC, d.created_at ASC
     LIMIT 1`,
    [req.params.id]
  );
  const row = result.rows[0];
  if (!row) {
    const reqCheck = await query(
      `SELECT ar.id, ar.beneficiary_id, ar.moderation_status, ar.assistance_status,
              ar.helper_bill_visibility, u.account_status AS beneficiary_account_status
       FROM assistance_requests ar
       JOIN users u ON u.id = ar.beneficiary_id
       WHERE ar.id = $1`,
      [req.params.id]
    );
    const access = evaluateDocumentAccess({ requestRow: reqCheck.rows[0], user: req.user });
    if (!access.allowed) {
      throw new AppError(access.statusCode, access.code, access.message);
    }
    throw new AppError(404, 'DOCUMENT_NOT_FOUND', 'No supporting bill document is attached to this request.');
  }
  await streamPrivateImage({ req, res, row });
}));

router.delete('/:id/images/:imageId', requireAuth, asyncHandler(async (req, res) => {
  const deletedFile = await withTransaction(async (client) => {
    const reqRes = await client.query(
      `SELECT id, beneficiary_id, assistance_status, document_id
       FROM assistance_requests
       WHERE id = $1
       FOR UPDATE`,
      [req.params.id]
    );
    const requestRow = reqRes.rows[0];
    if (!requestRow) throw new AppError(404, 'REQUEST_NOT_FOUND', 'Assistance request not found.');
    if (requestRow.beneficiary_id !== req.user.id && !req.user.is_admin) {
      throw new AppError(403, 'FORBIDDEN', 'You can only remove attachments from your own assistance request.');
    }
    if (NON_EDITABLE_ASSISTANCE_STATUSES.has(requestRow.assistance_status) && !req.user.is_admin) {
      throw new AppError(400, 'NOT_EDITABLE', 'Cannot remove attachments from a closed or completed request.');
    }

    const docRes = await client.query(
      `SELECT id, storage_provider, storage_key, attachment_kind,
              cloudinary_resource_type, cloudinary_delivery_type,
              cloudinary_master_key, cloudinary_display_key, cloudinary_thumbnail_key
       FROM documents
       WHERE id = $1 AND (request_id = $2 OR id = $3)
       LIMIT 1`,
      [req.params.imageId, requestRow.id, requestRow.document_id]
    );
    const doc = docRes.rows[0];
    if (!doc) throw new AppError(404, 'DOCUMENT_NOT_FOUND', 'Bill attachment not found.');

    await client.query(`DELETE FROM documents WHERE id = $1`, [doc.id]);

    if (requestRow.document_id === doc.id) {
      const nextRes = await client.query(
        `SELECT id FROM documents WHERE request_id = $1 ORDER BY sort_order ASC, created_at ASC LIMIT 1`,
        [requestRow.id]
      );
      await client.query(
        `UPDATE assistance_requests SET document_id = $1, updated_at = NOW() WHERE id = $2`,
        [nextRes.rows[0]?.id || null, requestRow.id]
      );
    }
    return doc;
  });

  await deletePrivateDocument({
    storageProvider: deletedFile.storage_provider,
    storageKey: deletedFile.storage_key,
    attachmentKind: deletedFile.attachment_kind,
    cloudinaryResourceType: deletedFile.cloudinary_resource_type,
    cloudinaryDeliveryType: deletedFile.cloudinary_delivery_type,
    cloudinaryMasterKey: deletedFile.cloudinary_master_key,
    cloudinaryDisplayKey: deletedFile.cloudinary_display_key,
    cloudinaryThumbnailKey: deletedFile.cloudinary_thumbnail_key
  });

  res.json({ success: true, deletedImageId: deletedFile.id });
}));

router.get('/:id/boost-eligibility', requireAuth, asyncHandler(async (req, res) => {
  const reqRes = await query(`SELECT * FROM assistance_requests WHERE id = $1`, [req.params.id]);
  const requestRow = reqRes.rows[0];
  if (!requestRow) {
    throw new AppError(404, 'REQUEST_NOT_FOUND', 'Assistance request not found.');
  }

  const remoteConfig = await getAdsRemoteConfig();
  const lastBoostRes = await query(
    `SELECT created_at FROM rewarded_ad_transactions
     WHERE user_id = $1 AND ssv_verified = TRUE
     ORDER BY created_at DESC LIMIT 1`,
    [req.user.id]
  );

  const eligibility = evaluateBoostEligibility({
    request: requestRow,
    userId: req.user.id,
    remoteConfig,
    lastUserBoostAt: lastBoostRes.rows[0]?.created_at || null
  });

  res.json(eligibility);
}));

export default router;
