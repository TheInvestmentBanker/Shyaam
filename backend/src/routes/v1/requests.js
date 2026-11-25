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
import { formatAssistanceRequest } from '../../utils/mappers.js';
import {
  MAX_IMAGES_PER_REQUEST,
  assertUploadsEnabled,
  validateDocumentUpload,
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
    files: MAX_IMAGES_PER_REQUEST
  }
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
  idempotencyKey: z.string().trim().min(8).max(128).optional()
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
  publicVisibility: z.enum(['ANONYMOUS', 'FIRST_NAME_ONLY', 'PUBLIC_NAME']).optional()
});

export const requestSchemas = {
  createRequestSchema,
  updateRequestSchema
};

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

const NON_EDITABLE_ASSISTANCE_STATUSES = new Set([
  'CLOSED',
  'REJECTED',
  'EXPIRED',
  'WITHDRAWN',
  'MUTUALLY_CONFIRMED',
  'DOCUMENTED'
]);

function extractIdempotencyKey(req, bodyKey) {
  const headerVal = req.headers['idempotency-key'];
  const raw = typeof headerVal === 'string' && headerVal.trim() ? headerVal.trim() : bodyKey;
  if (!raw) return null;
  const cleaned = String(raw).trim().slice(0, 128);
  return cleaned.length >= 8 ? cleaned : null;
}

async function fetchRequestImages(requestId, fallbackDocumentId = null) {
  const rows = await query(
    `SELECT id, original_filename, mime_type, size_bytes, sort_order, created_at
     FROM documents
     WHERE request_id = $1 OR ($2::uuid IS NOT NULL AND id = $2::uuid)
     ORDER BY sort_order ASC, created_at ASC`,
    [requestId, fallbackDocumentId]
  );
  return rows.rows;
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
    conditions.push(`ar.assistance_status IN ('AVAILABLE', 'CONTACT_REQUESTED', 'CONNECTED', 'ASSISTANCE_IN_PROGRESS')`);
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

    try {
      // Newly created requests ALWAYS enter PENDING_REVIEW / UNDER_REVIEW and remain private until human approval
      const inserted = await query(
        `INSERT INTO assistance_requests (
           beneficiary_id, category, institution_name, bill_reference,
           bill_amount, outstanding_amount, due_date, description,
           city, state, public_visibility, moderation_status,
           verification_status, assistance_status,
           urgency_tier, urgency_score, idempotency_key
         )
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, 'PENDING_REVIEW', 'SUBMITTED', 'UNDER_REVIEW', $12, $13, $14)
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
          calc.urgencyTier,
          calc.urgencyScore,
          idempotencyKey
        ]
      );

      const fullRow = await query(`${BASE_SELECT} WHERE ar.id = $1`, [inserted.rows[0].id]);
      await recordAuditEvent({
        actorId: req.user.id,
        actorRole: 'USER',
        eventType: 'REQUEST_CREATED_PENDING_REVIEW',
        targetType: 'assistance_request',
        targetId: inserted.rows[0].id,
        metadata: { category: input.category, urgencyTier: calc.urgencyTier, moderationStatus: 'PENDING_REVIEW' },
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

  const images = isOwnerOrAdmin ? await fetchRequestImages(row.id, row.document_id) : [];
  res.json({
    request: formatAssistanceRequest(row, {
      viewerId: req.user?.id || null,
      viewerIsAdmin: Boolean(req.user?.is_admin),
      images
    })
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

  await query(
    `UPDATE assistance_requests
     SET institution_name = COALESCE($1, institution_name),
         outstanding_amount = COALESCE($2, outstanding_amount),
         due_date = $3,
         description = COALESCE($4, description),
         city = COALESCE($5, city),
         state = COALESCE($6, state),
         public_visibility = COALESCE($7, public_visibility),
         moderation_status = $8,
         moderation_note = $9,
         verification_status = $10,
         assistance_status = $11,
         urgency_tier = $12,
         urgency_score = $13,
         updated_at = NOW()
     WHERE id = $14`,
    [
      input.institutionName ?? null,
      input.outstandingAmount ?? null,
      nextDue,
      input.description ?? null,
      input.city ?? null,
      input.state ?? null,
      input.publicVisibility ?? null,
      nextModerationStatus,
      nextModerationNote,
      nextVerificationStatus,
      nextAssistanceStatus,
      calc.urgencyTier,
      calc.urgencyScore,
      row.id
    ]
  );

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

async function handleImageUploads({ req, files }) {
  assertUploadsEnabled();
  if (!Array.isArray(files) || files.length === 0) {
    throw new AppError(400, 'FILE_REQUIRED', 'Please select at least one JPEG, PNG, or WebP bill image.');
  }
  const maxImages = Math.min(MAX_IMAGES_PER_REQUEST, env.maxImagesPerRequest || MAX_IMAGES_PER_REQUEST);
  if (files.length > maxImages) {
    throw new AppError(400, 'IMAGE_LIMIT_EXCEEDED', `A maximum of ${maxImages} bill images can be attached per request.`);
  }

  // Validate all uploaded files up front (magic bytes, <= 5 MB, JPEG/PNG/WebP only)
  for (const file of files) {
    validateDocumentUpload(file.buffer, file.originalname);
  }

  const storedFiles = [];
  try {
    const insertedDocs = await withTransaction(async (client) => {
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
        throw new AppError(403, 'FORBIDDEN', 'You can only upload bill images to your own assistance requests.');
      }
      if (NON_EDITABLE_ASSISTANCE_STATUSES.has(row.assistance_status)) {
        throw new AppError(400, 'NOT_EDITABLE', 'Cannot attach bill images to a closed or completed request.');
      }

      const countRes = await client.query(
        `SELECT COUNT(*)::int AS cnt
         FROM documents
         WHERE request_id = $1 OR ($2::uuid IS NOT NULL AND id = $2::uuid)`,
        [row.id, row.document_id]
      );
      const existingCount = countRes.rows[0].cnt;
      if (existingCount + files.length > maxImages) {
        const remaining = Math.max(0, maxImages - existingCount);
        throw new AppError(
          400,
          'IMAGE_LIMIT_EXCEEDED',
          `You can attach up to ${maxImages} images per request (${remaining} slot${remaining === 1 ? '' : 's'} remaining).`
        );
      }

      const created = [];
      for (let i = 0; i < files.length; i += 1) {
        const file = files[i];
        const stored = await storePrivateDocument({
          ownerId: req.user.id,
          buffer: file.buffer,
          originalFilename: file.originalname
        });
        storedFiles.push(stored);

        const docInsert = await client.query(
          `INSERT INTO documents (
             owner_id, request_id, sort_order, storage_provider, storage_key,
             original_filename, mime_type, size_bytes, sha256_checksum
           )
           VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9)
           RETURNING id, original_filename, mime_type, size_bytes, created_at`,
          [
            req.user.id,
            row.id,
            existingCount + i,
            stored.storageProvider,
            stored.storageKey,
            stored.sanitizedFilename,
            stored.mimeType,
            stored.sizeBytes,
            stored.sha256Checksum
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

    await recordAuditEvent({
      actorId: req.user.id,
      actorRole: 'USER',
      eventType: 'REQUEST_IMAGES_UPLOADED',
      targetType: 'assistance_request',
      targetId: req.params.id,
      metadata: { uploadedCount: insertedDocs.length },
      ipAddress: req.ip
    });

    return insertedDocs.map((doc) => ({
      id: doc.id,
      filename: doc.original_filename,
      mimeType: doc.mime_type,
      sizeBytes: doc.size_bytes,
      uploadedAt: new Date(doc.created_at).getTime()
    }));
  } catch (err) {
    // Roll back any private files written during a failed transaction
    await Promise.all(
      storedFiles.map((f) =>
        deletePrivateDocument({ storageProvider: f.storageProvider, storageKey: f.storageKey })
      )
    );
    throw err;
  }
}

router.post(
  '/:id/images',
  uploadRateLimiter,
  requireUploadsEnabled,
  requireAuth,
  uploadAccountLimiter,
  upload.array('images', MAX_IMAGES_PER_REQUEST),
  asyncHandler(async (req, res) => {
    const images = await handleImageUploads({ req, files: req.files || [] });
    res.status(201).json({
      images,
      document: images[0] || null
    });
  })
);

// Backward-compatible single-image upload alias enforcing the same JPEG/PNG/WebP + 7-image cap rules
router.post(
  '/:id/document',
  uploadRateLimiter,
  requireUploadsEnabled,
  requireAuth,
  uploadAccountLimiter,
  upload.single('document'),
  asyncHandler(async (req, res) => {
    const images = await handleImageUploads({ req, files: req.file ? [req.file] : [] });
    res.status(201).json({
      document: images[0],
      images
    });
  })
);

router.get('/:id/images', requireAuth, asyncHandler(async (req, res) => {
  const reqRes = await query(
    `SELECT id, beneficiary_id, document_id FROM assistance_requests WHERE id = $1`,
    [req.params.id]
  );
  const row = reqRes.rows[0];
  if (!row) {
    throw new AppError(404, 'REQUEST_NOT_FOUND', 'Assistance request not found.');
  }
  if (!req.user.is_admin && row.beneficiary_id !== req.user.id) {
    throw new AppError(
      403,
      'DOCUMENT_ACCESS_DENIED',
      'Original bill images are strictly private and accessible only to the request owner and authorized moderators.'
    );
  }
  const images = await fetchRequestImages(row.id, row.document_id);
  res.json({
    images: images.map((img) => ({
      id: img.id,
      filename: img.original_filename,
      mimeType: img.mime_type,
      sizeBytes: img.size_bytes,
      uploadedAt: new Date(img.created_at).getTime()
    }))
  });
}));

async function streamPrivateImage({ req, res, row }) {
  // Strict access control: ONLY the request beneficiary or an authorized administrator may read original bill images
  const authorized = Boolean(req.user.is_admin || row.beneficiary_id === req.user.id);
  if (!authorized) {
    throw new AppError(
      403,
      'DOCUMENT_ACCESS_DENIED',
      'Original bill images are strictly private and accessible only to the request owner and authorized moderators.'
    );
  }

  const buffer = await readPrivateDocument({
    storageProvider: row.storage_provider,
    storageKey: row.storage_key
  });

  const safeFilename = String(row.original_filename || 'bill.jpg').replace(/[^a-zA-Z0-9._-]/g, '_');
  res.setHeader('Content-Type', row.mime_type);
  res.setHeader('Content-Disposition', `inline; filename="${safeFilename}"`);
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('Cache-Control', 'private, no-store');
  res.send(buffer);
}

router.get('/:id/images/:imageId', requireAuth, asyncHandler(async (req, res) => {
  const result = await query(
    `SELECT ar.id AS request_id, ar.beneficiary_id,
            d.id AS document_id, d.storage_provider, d.storage_key, d.original_filename, d.mime_type
     FROM assistance_requests ar
     JOIN documents d ON (d.request_id = ar.id OR d.id = ar.document_id)
     WHERE ar.id = $1 AND d.id = $2
     LIMIT 1`,
    [req.params.id, req.params.imageId]
  );
  const row = result.rows[0];
  if (!row) {
    throw new AppError(404, 'DOCUMENT_NOT_FOUND', 'Requested bill image was not found.');
  }
  await streamPrivateImage({ req, res, row });
}));

router.get('/:id/document', requireAuth, asyncHandler(async (req, res) => {
  const result = await query(
    `SELECT ar.id AS request_id, ar.beneficiary_id,
            d.id AS document_id, d.storage_provider, d.storage_key, d.original_filename, d.mime_type
     FROM assistance_requests ar
     JOIN documents d ON (d.id = ar.document_id OR d.request_id = ar.id)
     WHERE ar.id = $1
     ORDER BY d.sort_order ASC, d.created_at ASC
     LIMIT 1`,
    [req.params.id]
  );
  const row = result.rows[0];
  if (!row) {
    throw new AppError(404, 'DOCUMENT_NOT_FOUND', 'No supporting bill image is attached to this request.');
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
      throw new AppError(403, 'FORBIDDEN', 'You can only remove images from your own assistance request.');
    }
    if (NON_EDITABLE_ASSISTANCE_STATUSES.has(requestRow.assistance_status) && !req.user.is_admin) {
      throw new AppError(400, 'NOT_EDITABLE', 'Cannot remove images from a closed or completed request.');
    }

    const docRes = await client.query(
      `SELECT id, storage_provider, storage_key
       FROM documents
       WHERE id = $1 AND (request_id = $2 OR id = $3)
       LIMIT 1`,
      [req.params.imageId, requestRow.id, requestRow.document_id]
    );
    const doc = docRes.rows[0];
    if (!doc) throw new AppError(404, 'DOCUMENT_NOT_FOUND', 'Bill image not found.');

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
    storageKey: deletedFile.storage_key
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
