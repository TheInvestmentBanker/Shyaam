import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import express from 'express';
import { z } from 'zod';
import { query, withTransaction } from '../../db/pool.js';
import { env } from '../../config/env.js';
import {
  requireAdmin,
  requireAdminPermission
} from '../../middleware/auth.js';
import { AppError, asyncHandler } from '../../middleware/errorHandler.js';
import { formatAssistanceRequest, formatUserSelf } from '../../utils/mappers.js';
import { calculateUrgencyRanking } from '../../utils/urgencyEngine.js';
import { recordAuditEvent } from '../../services/auditService.js';
import { createNotification } from '../../services/notificationService.js';
import {
  ADS_NUMERIC_LIMITS,
  DEFAULT_ADS_CONFIG,
  getAdminRolesMap,
  getAdsRemoteConfigDetails,
  getOpsThresholds,
  resolveLiveAdminRoleForRow,
  setAdminRoleAssignment,
  updateAdsRemoteConfig,
  updateOpsThresholds
} from '../../services/configService.js';
import {
  deletePrivateDocument,
  evaluateCloudinaryWarningPolicy,
  getCloudinaryStorageSummary,
  hasCompleteCloudinaryConfig
} from '../../services/storageService.js';
import { getRuntimeTelemetry } from '../../services/opsTelemetryService.js';
import {
  ADMIN_PERMISSIONS,
  canModifyUserSafetyStatus,
  resolveAdminRole
} from '../../utils/adminRbac.js';
import { generateOpaqueToken } from '../../utils/password.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const migrationsDir = path.resolve(__dirname, '../../../migrations');

const router = express.Router();

// Every admin route strictly requires server-verified is_admin === true
router.use(requireAdmin);

const MODERATION_DECISIONS = ['PENDING_REVIEW', 'APPROVED', 'REJECTED', 'NEEDS_CHANGES'];

const adsConfigPatchSchema = z
  .object({
    liveAdsEnabled: z.boolean().optional(),
    appOpenEnabled: z.boolean().optional(),
    nativeFeedEnabled: z.boolean().optional(),
    interstitialEnabled: z.boolean().optional(),
    bannerEnabled: z.boolean().optional(),
    rewardedUrgencyBoostEnabled: z.boolean().optional(),
    appOpenFrequencyMinutes: z
      .number()
      .int()
      .min(ADS_NUMERIC_LIMITS.appOpenFrequencyMinutes.min)
      .max(ADS_NUMERIC_LIMITS.appOpenFrequencyMinutes.max)
      .optional(),
    interstitialCooldownSeconds: z
      .number()
      .int()
      .min(ADS_NUMERIC_LIMITS.interstitialCooldownSeconds.min)
      .max(ADS_NUMERIC_LIMITS.interstitialCooldownSeconds.max)
      .optional(),
    interstitialTabSwitchEveryN: z
      .number()
      .int()
      .min(ADS_NUMERIC_LIMITS.interstitialTabSwitchEveryN.min)
      .max(ADS_NUMERIC_LIMITS.interstitialTabSwitchEveryN.max)
      .optional(),
    nativeAdEveryNOrganicCards: z
      .number()
      .int()
      .min(ADS_NUMERIC_LIMITS.nativeAdEveryNOrganicCards.min)
      .max(ADS_NUMERIC_LIMITS.nativeAdEveryNOrganicCards.max)
      .optional(),
    rewardedFrequencyMinutes: z
      .number()
      .int()
      .min(ADS_NUMERIC_LIMITS.rewardedFrequencyMinutes.min)
      .max(ADS_NUMERIC_LIMITS.rewardedFrequencyMinutes.max)
      .optional(),
    urgencyBoostDurationMinutes: z
      .number()
      .int()
      .min(ADS_NUMERIC_LIMITS.urgencyBoostDurationMinutes.min)
      .max(ADS_NUMERIC_LIMITS.urgencyBoostDurationMinutes.max)
      .optional(),
    reason: z.string().trim().max(300).optional()
  })
  .strict()
  .refine(
    (v) => Object.keys(v).some((k) => k !== 'reason' && v[k] !== undefined),
    { message: 'Provide at least one remote ad setting to update.' }
  );

const opsThresholdsPatchSchema = z
  .object({
    pendingModerationWarning: z.number().int().min(1).max(10000).optional(),
    openReportsWarning: z.number().int().min(1).max(10000).optional(),
    storageUsedMbWarning: z.number().int().min(10).max(1000000).optional(),
    storageObjectsWarning: z.number().int().min(10).max(1000000).optional(),
    monthlyBandwidthMbWarning: z.number().int().min(50).max(5000000).optional()
  })
  .strict()
  .refine((v) => Object.keys(v).length > 0, {
    message: 'Provide at least one threshold value to update.'
  });

function maskPhoneNumber(mobile = '') {
  const clean = String(mobile || '').trim();
  if (clean.length <= 4) return clean ? '••••' : '';
  return `${'•'.repeat(Math.max(4, clean.length - 4))}${clean.slice(-4)}`;
}

function buildOperationalAlerts({ pendingVerificationRequests, pendingReports, totalBytes, totalFiles, thresholds }) {
  const alerts = [];
  if (pendingVerificationRequests >= thresholds.pendingModerationWarning) {
    alerts.push({
      id: 'pending-moderation-high',
      severity: 'warning',
      title: 'Moderation Queue Threshold Exceeded',
      detail: `${pendingVerificationRequests} requests await review (warning threshold: ${thresholds.pendingModerationWarning}).`,
      href: '/requests?status=PENDING_REVIEW'
    });
  }
  if (pendingReports >= thresholds.openReportsWarning) {
    alerts.push({
      id: 'open-reports-high',
      severity: 'error',
      title: 'Open Safety Reports Elevated',
      detail: `${pendingReports} safety reports require triage (warning threshold: ${thresholds.openReportsWarning}).`,
      href: '/reports'
    });
  }
  const usedMb = totalBytes / (1024 * 1024);
  if (usedMb >= thresholds.storageUsedMbWarning) {
    alerts.push({
      id: 'storage-mb-warning',
      severity: 'warning',
      title: 'Tracked Bill Storage Near Internal Warning Threshold',
      detail: `${usedMb.toFixed(1)} MB tracked across uploaded bill files (internal threshold: ${thresholds.storageUsedMbWarning} MB).`,
      href: '/infrastructure'
    });
  }
  if (totalFiles >= thresholds.storageObjectsWarning) {
    alerts.push({
      id: 'storage-objects-warning',
      severity: 'warning',
      title: 'Tracked Bill Objects Near Internal Warning Threshold',
      detail: `${totalFiles} bill attachment rows recorded (internal threshold: ${thresholds.storageObjectsWarning}).`,
      href: '/infrastructure'
    });
  }
  return alerts;
}

router.get(
  '/overview',
  requireAdminPermission(ADMIN_PERMISSIONS.VIEW_OVERVIEW),
  asyncHandler(async (_req, res) => {
    const [
      usersRes,
      reqRes,
      reportsRes,
      recordsRes,
      connectionsRes,
      boostsRes,
      docsRes,
      adsDetails,
      thresholdsData
    ] = await Promise.all([
      query(`
        SELECT COUNT(*)::int AS total,
               COUNT(*) FILTER (WHERE account_status = 'ACTIVE')::int AS active,
               COUNT(*) FILTER (WHERE account_status = 'SUSPENDED')::int AS suspended,
               COUNT(*) FILTER (WHERE account_status = 'UNDER_REVIEW')::int AS under_review
        FROM users
        WHERE account_status <> 'DELETED'
      `),
      query(`
        SELECT COUNT(*)::int AS total,
               COUNT(*) FILTER (WHERE moderation_status IN ('PENDING_REVIEW', 'NEEDS_CHANGES'))::int AS pending_verification,
               COUNT(*) FILTER (WHERE moderation_status = 'APPROVED')::int AS approved,
               COUNT(*) FILTER (WHERE moderation_status = 'REJECTED')::int AS rejected,
               COUNT(*) FILTER (WHERE moderation_status = 'NEEDS_CHANGES')::int AS needs_changes
        FROM assistance_requests
      `),
      query(`
        SELECT COUNT(*)::int AS pending,
               COUNT(*) FILTER (WHERE status IN ('RESOLVED', 'DISMISSED'))::int AS closed
        FROM user_reports
      `),
      query(`SELECT COUNT(*)::int AS confirmed FROM assistance_records WHERE confirmation_status IN ('MUTUALLY_CONFIRMED', 'DOCUMENTED_SETTLEMENT')`),
      query(`SELECT COUNT(*)::int AS pending FROM contact_requests WHERE status = 'PENDING'`),
      query(`SELECT COUNT(*)::int AS active FROM assistance_requests WHERE boost_active_until > NOW()`),
      query(`
        SELECT COUNT(*)::int AS total_files,
               COUNT(*) FILTER (WHERE LOWER(mime_type) <> 'application/pdf')::int AS image_files,
               COUNT(*) FILTER (WHERE LOWER(mime_type) = 'application/pdf')::int AS pdf_files,
               COALESCE(SUM(size_bytes), 0)::bigint AS total_bytes
        FROM documents
      `),
      getAdsRemoteConfigDetails(),
      getOpsThresholds()
    ]);

    const u = usersRes.rows[0];
    const r = reqRes.rows[0];
    const rep = reportsRes.rows[0];
    const d = docsRes.rows[0];
    const totalBytes = Number(d.total_bytes || 0);

    const operationalAlerts = buildOperationalAlerts({
      pendingVerificationRequests: r.pending_verification,
      pendingReports: rep.pending,
      totalBytes,
      totalFiles: d.total_files,
      thresholds: thresholdsData.thresholds
    });

    res.json({
      metrics: {
        totalUsers: u.total,
        activeUsers: u.active,
        suspendedUsers: u.suspended,
        underReviewUsers: u.under_review,
        totalRequests: r.total,
        pendingVerificationRequests: r.pending_verification,
        approvedRequests: r.approved,
        rejectedRequests: r.rejected,
        needsChangesRequests: r.needs_changes,
        pendingReports: rep.pending,
        resolvedReports: rep.closed,
        mutuallyConfirmedAssistance: recordsRes.rows[0].confirmed,
        pendingConnections: connectionsRes.rows[0].pending,
        activeUrgencyBoosts: boostsRes.rows[0].active,
        storageTotalFiles: d.total_files,
        storageImageFiles: d.image_files,
        storagePdfFiles: d.pdf_files,
        storageTrackedBytes: totalBytes,
        storageMetricsAvailable: true,
        storageProviderConfigured: hasCompleteCloudinaryConfig(env.cloudinary),
        uploadsEnabled: env.uploadsEnabled,
        storageMode: env.storageMode,
        liveAdsEnabled: adsDetails.config.liveAdsEnabled,
        rewardedUrgencyBoostEnabled: adsDetails.config.rewardedUrgencyBoostEnabled
      },
      operationalAlerts
    });
  })
);

router.get(
  '/users',
  requireAdminPermission(ADMIN_PERMISSIONS.VIEW_USERS),
  asyncHandler(async (_req, res) => {
    const [rows, rolesMap] = await Promise.all([
      query(
        `SELECT id, email, mobile_number, full_name, display_name, city, state,
                public_visibility, recognition_preference, is_admin, email_verified,
                account_status, created_at
         FROM users
         WHERE account_status <> 'DELETED'
         ORDER BY created_at DESC
         LIMIT 200`
      ),
      getAdminRolesMap()
    ]);

    res.json({
      items: rows.rows.map((row) => {
        const formatted = formatUserSelf(
          { ...row, mobile_number: maskPhoneNumber(row.mobile_number) },
          row.is_admin ? rolesMap[row.id] ?? null : null
        );
        return formatted;
      })
    });
  })
);

router.get(
  '/users/:id/detail',
  requireAdminPermission(ADMIN_PERMISSIONS.VIEW_USERS),
  asyncHandler(async (req, res) => {
    const userRes = await query(
      `SELECT id, email, mobile_number, full_name, display_name, city, state,
              public_visibility, recognition_preference, is_admin, email_verified,
              account_status, created_at
       FROM users
       WHERE id = $1 AND account_status <> 'DELETED'`,
      [req.params.id]
    );
    const userRow = userRes.rows[0];
    if (!userRow) throw new AppError(404, 'USER_NOT_FOUND', 'User not found.');

    const adminRole = await resolveLiveAdminRoleForRow(userRow);
    const [requestsRes, recordsRes, reportsRes] = await Promise.all([
      query(
        `SELECT id, category, institution_name, bill_amount, outstanding_amount,
                moderation_status, assistance_status, helper_bill_visibility, created_at
         FROM assistance_requests
         WHERE beneficiary_id = $1
         ORDER BY created_at DESC
         LIMIT 20`,
        [userRow.id]
      ).catch(async (err) => {
        if (err?.code !== '42703') throw err;
        return query(
          `SELECT id, category, institution_name, bill_amount, outstanding_amount,
                  moderation_status, assistance_status, created_at
           FROM assistance_requests
           WHERE beneficiary_id = $1
           ORDER BY created_at DESC
           LIMIT 20`,
          [userRow.id]
        );
      }),
      query(
        `SELECT
           COUNT(*) FILTER (WHERE donor_id = $1 AND confirmation_status IN ('MUTUALLY_CONFIRMED', 'DOCUMENTED_SETTLEMENT'))::int AS helped_count,
           COUNT(*) FILTER (WHERE beneficiary_id = $1 AND confirmation_status IN ('MUTUALLY_CONFIRMED', 'DOCUMENTED_SETTLEMENT'))::int AS received_count
         FROM assistance_records
         WHERE donor_id = $1 OR beneficiary_id = $1`,
        [userRow.id]
      ),
      query(
        `SELECT ur.id, ur.report_category, ur.status, ur.created_at,
                COUNT(*) OVER ()::int AS total_against
         FROM user_reports ur
         WHERE ur.reported_user_id = $1
         ORDER BY ur.created_at DESC
         LIMIT 10`,
        [userRow.id]
      )
    ]);

    res.json({
      user: formatUserSelf(
        { ...userRow, mobile_number: maskPhoneNumber(userRow.mobile_number) },
        adminRole
      ),
      activity: {
        requestCount: requestsRes.rows.length,
        recentRequests: requestsRes.rows.map((r) => ({
          id: r.id,
          category: r.category,
          institutionName: r.institution_name,
          billAmount: Number(r.bill_amount),
          outstandingAmount: Number(r.outstanding_amount),
          moderationStatus: r.moderation_status,
          assistanceStatus: r.assistance_status,
          helperBillVisibility: Boolean(r.helper_bill_visibility),
          createdAt: new Date(r.created_at).getTime()
        })),
        helpedCount: recordsRes.rows[0]?.helped_count || 0,
        receivedCount: recordsRes.rows[0]?.received_count || 0,
        reportsAgainstCount: reportsRes.rows[0]?.total_against || 0,
        recentReportsAgainst: reportsRes.rows.map((rep) => ({
          id: rep.id,
          reportCategory: rep.report_category,
          status: rep.status,
          createdAt: new Date(rep.created_at).getTime()
        }))
      }
    });
  })
);

router.post(
  '/users/:id/status',
  requireAdminPermission(ADMIN_PERMISSIONS.MANAGE_USER_STATUS),
  asyncHandler(async (req, res) => {
    const { status } = z.object({ status: z.enum(['ACTIVE', 'SUSPENDED', 'UNDER_REVIEW']) }).parse(req.body);
    if (req.params.id === req.user.id && status !== 'ACTIVE') {
      throw new AppError(400, 'CANNOT_SUSPEND_SELF', 'Administrators cannot suspend their own active account.');
    }

    const targetRes = await query(
      `SELECT id, is_admin, account_status FROM users WHERE id = $1 AND account_status <> 'DELETED'`,
      [req.params.id]
    );
    const targetUser = targetRes.rows[0];
    if (!targetUser) throw new AppError(404, 'USER_NOT_FOUND', 'User not found.');

    const targetAdminRole = await resolveLiveAdminRoleForRow(targetUser);
    if (
      !canModifyUserSafetyStatus({
        actorRole: req.user.adminRole,
        targetIsAdmin: targetUser.is_admin,
        targetAdminRole
      })
    ) {
      throw new AppError(
        403,
        'SUPER_ADMIN_PROTECTED',
        'Only a Super Administrator can modify the account status of a Super Administrator.'
      );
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
      actorRole: req.user.adminRole || 'ADMIN',
      eventType: `ADMIN_USER_STATUS_${status}`,
      targetType: 'user',
      targetId: req.params.id,
      metadata: {
        previousStatus: targetUser.account_status,
        nextStatus: status
      },
      ipAddress: req.ip
    });

    res.json({ success: true, userId: req.params.id, accountStatus: status });
  })
);

router.post(
  '/users/:id/delete',
  requireAdminPermission(ADMIN_PERMISSIONS.DELETE_USERS),
  asyncHandler(async (req, res) => {
    const input = z
      .object({
        confirmText: z.literal('DELETE'),
        reason: z.string().trim().min(5, 'Provide a reason (at least 5 characters) for account deletion.').max(500)
      })
      .parse(req.body);

    if (req.params.id === req.user.id) {
      throw new AppError(400, 'CANNOT_DELETE_SELF', 'Super Administrators cannot delete their own account from the Operations Centre.');
    }

    const targetRes = await query(
      `SELECT id, email, is_admin, account_status FROM users WHERE id = $1 AND account_status <> 'DELETED'`,
      [req.params.id]
    );
    const targetUser = targetRes.rows[0];
    if (!targetUser) throw new AppError(404, 'USER_NOT_FOUND', 'User not found or already deleted.');

    const targetRole = await resolveLiveAdminRoleForRow(targetUser);
    if (targetUser.is_admin && targetRole === 'SUPER_ADMIN') {
      throw new AppError(403, 'SUPER_ADMIN_PROTECTED', 'Cannot delete or anonymize another Super Administrator account.');
    }

    const anonymizedEmail = `deleted+${targetUser.id}@deleted.shyaam.local`;
    const deletedPasswordHash = `deleted:${generateOpaqueToken(24)}`;

    const ownedDocs = await withTransaction(async (client) => {
      const docsRes = await client.query(
        `SELECT id, storage_provider, storage_key, attachment_kind,
                cloudinary_resource_type, cloudinary_delivery_type,
                cloudinary_master_key, cloudinary_display_key, cloudinary_thumbnail_key
         FROM documents
         WHERE owner_id = $1`,
        [targetUser.id]
      );
      await client.query(
        `UPDATE users
         SET email = $1,
             mobile_number = '',
             password_hash = $2,
             full_name = 'Deleted Account',
             display_name = 'Deleted User',
             city = '',
             state = '',
             public_visibility = 'ANONYMOUS',
             recognition_preference = 'OPT_OUT',
             is_admin = FALSE,
             account_status = 'DELETED',
             deleted_at = NOW(),
             updated_at = NOW()
         WHERE id = $3`,
        [anonymizedEmail, deletedPasswordHash, targetUser.id]
      );
      await client.query(
        `UPDATE assistance_requests
         SET assistance_status = CASE
               WHEN assistance_status NOT IN ('CLOSED', 'REJECTED', 'EXPIRED', 'WITHDRAWN', 'MUTUALLY_CONFIRMED', 'DOCUMENTED')
               THEN 'WITHDRAWN'
               ELSE assistance_status
             END,
             document_id = NULL,
             updated_at = NOW()
         WHERE beneficiary_id = $1`,
        [targetUser.id]
      );
      await client.query(`DELETE FROM documents WHERE owner_id = $1`, [targetUser.id]);
      await client.query(
        `UPDATE contact_consents
         SET consent_status = 'REVOKED',
             shared_contact_detail = '',
             revoked_at = COALESCE(revoked_at, NOW())
         WHERE beneficiary_id = $1`,
        [targetUser.id]
      );
      await client.query(`UPDATE refresh_tokens SET revoked_at = NOW() WHERE user_id = $1`, [targetUser.id]);
      await client.query(`DELETE FROM auth_action_tokens WHERE user_id = $1`, [targetUser.id]);
      await client.query(`DELETE FROM notifications WHERE user_id = $1`, [targetUser.id]);
      await client.query(`DELETE FROM fcm_tokens WHERE user_id = $1`, [targetUser.id]);
      return docsRes.rows;
    });

    if (targetUser.is_admin) {
      await setAdminRoleAssignment(targetUser.id, null);
    }

    for (const doc of ownedDocs) {
      await deletePrivateDocument({
        storageProvider: doc.storage_provider,
        storageKey: doc.storage_key,
        attachmentKind: doc.attachment_kind,
        cloudinaryResourceType: doc.cloudinary_resource_type,
        cloudinaryDeliveryType: doc.cloudinary_delivery_type,
        cloudinaryMasterKey: doc.cloudinary_master_key,
        cloudinaryDisplayKey: doc.cloudinary_display_key,
        cloudinaryThumbnailKey: doc.cloudinary_thumbnail_key
      });
    }

    await recordAuditEvent({
      actorId: req.user.id,
      actorRole: req.user.adminRole || 'SUPER_ADMIN',
      eventType: 'ADMIN_USER_DELETED',
      targetType: 'user',
      targetId: targetUser.id,
      metadata: {
        reason: input.reason,
        documentsRemoved: ownedDocs.length
      },
      ipAddress: req.ip
    });

    res.json({
      success: true,
      userId: targetUser.id,
      documentsRemoved: ownedDocs.length
    });
  })
);

router.get(
  '/admin-accounts',
  requireAdminPermission(ADMIN_PERMISSIONS.MANAGE_ADMIN_ROLES),
  asyncHandler(async (_req, res) => {
    const [rows, rolesMap] = await Promise.all([
      query(
        `SELECT id, email, full_name, display_name, is_admin, account_status, email_verified, created_at
         FROM users
         WHERE is_admin = TRUE AND account_status <> 'DELETED'
         ORDER BY created_at ASC`
      ),
      getAdminRolesMap()
    ]);

    res.json({
      items: rows.rows.map((r) => ({
        id: r.id,
        email: r.email,
        fullName: r.full_name,
        displayName: r.display_name,
        isAdmin: Boolean(r.is_admin),
        adminRole: resolveAdminRole({
          isAdmin: true,
          fallbackRole: rolesMap[r.id] ?? null
        }),
        accountStatus: r.account_status,
        emailVerified: Boolean(r.email_verified),
        createdAt: new Date(r.created_at).getTime()
      }))
    });
  })
);

router.post(
  '/admin-accounts/:id/role',
  requireAdminPermission(ADMIN_PERMISSIONS.MANAGE_ADMIN_ROLES),
  asyncHandler(async (req, res) => {
    const input = z
      .object({
        role: z.enum(['SUPER_ADMIN', 'MODERATOR', 'OPERATIONS', 'DEVELOPER']).nullable(),
        reason: z.string().trim().max(300).optional()
      })
      .parse(req.body);

    if (req.params.id === req.user.id && input.role !== 'SUPER_ADMIN') {
      throw new AppError(
        400,
        'CANNOT_DEMOTE_SELF',
        'Super Administrators cannot downgrade or revoke their own Super Admin access.'
      );
    }

    const targetRes = await query(
      `SELECT id, email, display_name, is_admin, account_status
       FROM users
       WHERE id = $1 AND account_status <> 'DELETED'`,
      [req.params.id]
    );
    const target = targetRes.rows[0];
    if (!target) throw new AppError(404, 'USER_NOT_FOUND', 'Target account not found.');
    if (input.role && target.account_status !== 'ACTIVE') {
      throw new AppError(400, 'TARGET_INACTIVE', 'Only ACTIVE accounts can be assigned an administrator role.');
    }

    const currentTargetRole = await resolveLiveAdminRoleForRow(target);
    if (target.is_admin && currentTargetRole === 'SUPER_ADMIN' && input.role !== 'SUPER_ADMIN') {
      const [adminsRes, rolesMap] = await Promise.all([
        query(`SELECT id, is_admin FROM users WHERE is_admin = TRUE AND account_status = 'ACTIVE'`),
        getAdminRolesMap()
      ]);
      const remainingSuperAdmins = adminsRes.rows.filter((row) => {
        if (row.id === target.id) return false;
        return resolveAdminRole({ isAdmin: true, fallbackRole: rolesMap[row.id] ?? null }) === 'SUPER_ADMIN';
      });
      if (remainingSuperAdmins.length === 0) {
        throw new AppError(
          409,
          'LAST_SUPER_ADMIN_PROTECTED',
          'At least one active Super Administrator account must remain configured.'
        );
      }
    }

    const updated = await setAdminRoleAssignment(target.id, input.role);
    if (!updated.isAdmin) {
      await query(`UPDATE refresh_tokens SET revoked_at = NOW() WHERE user_id = $1`, [target.id]);
    }

    await recordAuditEvent({
      actorId: req.user.id,
      actorRole: req.user.adminRole || 'SUPER_ADMIN',
      eventType: input.role ? 'ADMIN_ROLE_ASSIGNED' : 'ADMIN_ROLE_REVOKED',
      targetType: 'user',
      targetId: target.id,
      metadata: {
        previousAdminRole: currentTargetRole,
        nextAdminRole: updated.adminRole,
        reason: input.reason || null
      },
      ipAddress: req.ip
    });

    res.json({
      success: true,
      userId: target.id,
      isAdmin: updated.isAdmin,
      adminRole: updated.adminRole
    });
  })
);

router.get(
  '/requests',
  requireAdminPermission(ADMIN_PERMISSIONS.VIEW_REQUESTS),
  asyncHandler(async (req, res) => {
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

    const requestIds = rows.rows.map((r) => r.id);
    const legacyDocIds = rows.rows.map((r) => r.document_id).filter(Boolean);
    const imagesByRequest = new Map();

    if (requestIds.length > 0) {
      let docsRes;
      try {
        docsRes = await query(
          `SELECT id, request_id, original_filename, mime_type, size_bytes,
                  attachment_kind, pdf_page_count, sort_order, created_at
           FROM documents
           WHERE request_id = ANY($1::uuid[]) OR id = ANY($2::uuid[])
           ORDER BY sort_order ASC, created_at ASC`,
          [requestIds, legacyDocIds]
        );
      } catch (err) {
        if (err?.code !== '42703') throw err;
        docsRes = await query(
          `SELECT id, request_id, original_filename, mime_type, size_bytes,
                  sort_order, created_at
           FROM documents
           WHERE request_id = ANY($1::uuid[]) OR id = ANY($2::uuid[])
           ORDER BY sort_order ASC, created_at ASC`,
          [requestIds, legacyDocIds]
        );
      }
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
  })
);

router.get(
  '/requests/:id/moderation-history',
  requireAdminPermission(ADMIN_PERMISSIONS.VIEW_REQUESTS),
  asyncHandler(async (req, res) => {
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
  })
);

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

router.post(
  '/requests/:id/moderate',
  requireAdminPermission(ADMIN_PERMISSIONS.MODERATE_REQUESTS),
  asyncHandler(async (req, res) => {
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
      actorRole: req.user.adminRole || 'ADMIN',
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
  })
);

router.get(
  '/reports',
  requireAdminPermission(ADMIN_PERMISSIONS.VIEW_REPORTS),
  asyncHandler(async (_req, res) => {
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
  })
);

router.post(
  '/reports/:id/status',
  requireAdminPermission(ADMIN_PERMISSIONS.MANAGE_REPORTS),
  asyncHandler(async (req, res) => {
    const { status } = z.object({ status: z.enum(['INVESTIGATING', 'RESOLVED', 'DISMISSED']) }).parse(req.body);
    const updated = await query(
      `UPDATE user_reports SET status = $1, reviewed_by = $2, reviewed_at = NOW() WHERE id = $3 RETURNING id`,
      [status, req.user.id, req.params.id]
    );
    if (updated.rows.length === 0) throw new AppError(404, 'REPORT_NOT_FOUND', 'Report not found.');

    await recordAuditEvent({
      actorId: req.user.id,
      actorRole: req.user.adminRole || 'ADMIN',
      eventType: `ADMIN_REPORT_${status}`,
      targetType: 'user_report',
      targetId: req.params.id,
      ipAddress: req.ip
    });

    res.json({ success: true, reportId: req.params.id, status });
  })
);

router.get(
  '/audit-logs',
  requireAdminPermission(ADMIN_PERMISSIONS.VIEW_AUDIT_LOGS),
  asyncHandler(async (req, res) => {
    const targetType = req.query.targetType ? String(req.query.targetType).trim() : null;
    const eventType = req.query.eventType ? String(req.query.eventType).trim() : null;
    const params = [];
    const conditions = [];

    if (targetType) {
      params.push(targetType);
      conditions.push(`ae.target_type = $${params.length}`);
    }
    if (eventType) {
      params.push(eventType);
      conditions.push(`ae.event_type = $${params.length}`);
    }
    const whereSql = conditions.length > 0 ? `WHERE ${conditions.join(' AND ')}` : '';

    const rows = await query(
      `SELECT ae.id, ae.actor_id, ae.actor_role, ae.event_type, ae.target_type, ae.target_id,
              ae.metadata, ae.created_at, u.display_name AS actor_name
       FROM audit_events ae
       LEFT JOIN users u ON u.id = ae.actor_id
       ${whereSql}
       ORDER BY ae.created_at DESC
       LIMIT 250`,
      params
    );
    res.json({
      items: rows.rows.map((r) => ({
        id: r.id,
        actorId: r.actor_id,
        actorName: r.actor_name || null,
        actorRole: r.actor_role,
        eventType: r.event_type,
        targetType: r.target_type,
        targetId: r.target_id,
        metadata: r.metadata,
        createdAt: new Date(r.created_at).getTime()
      }))
    });
  })
);

router.get(
  '/ads-config',
  requireAdminPermission(ADMIN_PERMISSIONS.VIEW_ADS),
  asyncHandler(async (_req, res) => {
    const details = await getAdsRemoteConfigDetails();
    res.json({
      config: {
        ...details.config,
        version: details.version,
        updatedAt: details.updatedAt
      }
    });
  })
);

router.patch(
  '/ads-config',
  requireAdminPermission(ADMIN_PERMISSIONS.EDIT_ADS),
  asyncHandler(async (req, res) => {
    const parsed = adsConfigPatchSchema.parse(req.body);
    const { reason, ...patch } = parsed;

    const outcome = await updateAdsRemoteConfig(patch);
    await recordAuditEvent({
      actorId: req.user.id,
      actorRole: req.user.adminRole || 'ADMIN',
      eventType: 'ADMIN_UPDATED_ADS_CONFIG',
      targetType: 'remote_config',
      targetId: 'ads',
      metadata: {
        version: outcome.version,
        reason: reason || null,
        patch,
        changedFields: outcome.changedFields,
        previousConfig: outcome.previous,
        nextConfig: outcome.config,
        actorName: req.user.display_name || req.user.full_name || 'Administrator'
      },
      ipAddress: req.ip
    });

    res.json({
      config: {
        ...outcome.config,
        version: outcome.version,
        updatedAt: outcome.updatedAt
      }
    });
  })
);

router.get(
  '/ads-config/history',
  requireAdminPermission(ADMIN_PERMISSIONS.VIEW_ADS),
  asyncHandler(async (_req, res) => {
    const rows = await query(
      `SELECT ae.id, ae.actor_id, ae.actor_role, ae.event_type, ae.metadata, ae.created_at,
              u.display_name AS actor_display_name, u.email AS actor_email
       FROM audit_events ae
       LEFT JOIN users u ON u.id = ae.actor_id
       WHERE ae.target_type = 'remote_config' AND ae.target_id = 'ads'
       ORDER BY ae.created_at DESC
       LIMIT 50`
    );

    res.json({
      items: rows.rows.map((r) => {
        const meta = r.metadata && typeof r.metadata === 'object' ? r.metadata : {};
        return {
          id: r.id,
          eventType: r.event_type,
          actorId: r.actor_id,
          actorName: meta.actorName || r.actor_display_name || r.actor_email || 'Administrator',
          actorRole: r.actor_role,
          version: typeof meta.version === 'number' ? meta.version : null,
          reason: typeof meta.reason === 'string' ? meta.reason : null,
          changedFields: meta.changedFields || null,
          previousConfig: meta.previousConfig || null,
          nextConfig: meta.nextConfig || null,
          rollbackFromAuditId: meta.rollbackFromAuditId || null,
          createdAt: new Date(r.created_at).getTime()
        };
      })
    });
  })
);

router.post(
  '/ads-config/rollback',
  requireAdminPermission(ADMIN_PERMISSIONS.EDIT_ADS),
  asyncHandler(async (req, res) => {
    const input = z
      .object({
        auditEventId: z.string().uuid(),
        reason: z.string().trim().min(3, 'Provide a brief reason for rolling back ad configuration.').max(300)
      })
      .parse(req.body);

    const histRes = await query(
      `SELECT id, metadata
       FROM audit_events
       WHERE id = $1 AND target_type = 'remote_config' AND target_id = 'ads'
       LIMIT 1`,
      [input.auditEventId]
    );
    const entry = histRes.rows[0];
    if (!entry) {
      throw new AppError(404, 'ADS_HISTORY_NOT_FOUND', 'Target ad configuration snapshot was not found.');
    }

    const meta = entry.metadata && typeof entry.metadata === 'object' ? entry.metadata : {};
    const snapshot = meta.nextConfig || meta.previousConfig;
    if (!snapshot || typeof snapshot !== 'object') {
      throw new AppError(
        409,
        'SNAPSHOT_UNAVAILABLE',
        'This legacy audit entry does not contain a restorable full configuration snapshot.'
      );
    }

    const validatedPatch = {};
    for (const key of Object.keys(DEFAULT_ADS_CONFIG)) {
      if (snapshot[key] !== undefined) {
        validatedPatch[key] = snapshot[key];
      }
    }
    const cleanPatch = adsConfigPatchSchema.parse(validatedPatch);
    const outcome = await updateAdsRemoteConfig(cleanPatch);

    await recordAuditEvent({
      actorId: req.user.id,
      actorRole: req.user.adminRole || 'ADMIN',
      eventType: 'ADMIN_ROLLED_BACK_ADS_CONFIG',
      targetType: 'remote_config',
      targetId: 'ads',
      metadata: {
        version: outcome.version,
        reason: input.reason,
        rollbackFromAuditId: entry.id,
        changedFields: outcome.changedFields,
        previousConfig: outcome.previous,
        nextConfig: outcome.config,
        actorName: req.user.display_name || req.user.full_name || 'Administrator'
      },
      ipAddress: req.ip
    });

    res.json({
      config: {
        ...outcome.config,
        version: outcome.version,
        updatedAt: outcome.updatedAt
      },
      rolledBackFromAuditId: entry.id
    });
  })
);

router.get(
  '/ads-analytics',
  requireAdminPermission(ADMIN_PERMISSIONS.VIEW_ADS),
  asyncHandler(async (_req, res) => {
    const [aggRes, recentRes, activeBoostsRes, configDetails] = await Promise.all([
      query(`
        SELECT COUNT(*)::int AS total_transactions,
               COUNT(*) FILTER (WHERE ssv_verified = TRUE)::int AS verified_transactions,
               COUNT(*) FILTER (WHERE created_at >= NOW() - INTERVAL '24 hours')::int AS last_24h,
               COUNT(*) FILTER (WHERE created_at >= NOW() - INTERVAL '7 days')::int AS last_7d,
               COUNT(DISTINCT request_id)::int AS unique_requests,
               COUNT(DISTINCT user_id)::int AS unique_users
        FROM rewarded_ad_transactions
      `),
      query(`
        SELECT rat.id, rat.request_id, rat.reward_item, rat.ssv_verified,
               rat.boost_starts_at, rat.boost_expires_at, rat.created_at,
               ar.institution_name, ar.urgency_tier
        FROM rewarded_ad_transactions rat
        LEFT JOIN assistance_requests ar ON ar.id = rat.request_id
        ORDER BY rat.created_at DESC
        LIMIT 15
      `),
      query(`SELECT COUNT(*)::int AS active FROM assistance_requests WHERE boost_active_until > NOW()`),
      getAdsRemoteConfigDetails()
    ]);

    const agg = aggRes.rows[0];
    res.json({
      admobReporting: {
        configured: false,
        provider: 'ADMOB_REPORTING_API',
        status: 'NOT_CONFIGURED',
        message:
          'Google AdMob Reporting API integration is not connected in the backend runtime. Impressions, fill rate, eCPM, and estimated revenue must be checked in the Google AdMob console until server-to-server Reporting API credentials are provisioned.'
      },
      appTelemetry: {
        totalBoostTransactions: agg.total_transactions,
        verifiedBoostTransactions: agg.verified_transactions,
        boostsLast24h: agg.last_24h,
        boostsLast7d: agg.last_7d,
        uniqueBoostedRequests: agg.unique_requests,
        uniqueBoostedUsers: agg.unique_users,
        activeBoostsNow: activeBoostsRes.rows[0].active,
        recentBoosts: recentRes.rows.map((r) => ({
          id: r.id,
          requestId: r.request_id,
          institutionName: r.institution_name || 'Assistance Request',
          urgencyTier: r.urgency_tier || null,
          rewardItem: r.reward_item,
          ssvVerified: Boolean(r.ssv_verified),
          boostStartsAt: new Date(r.boost_starts_at).getTime(),
          boostExpiresAt: new Date(r.boost_expires_at).getTime(),
          createdAt: new Date(r.created_at).getTime()
        }))
      },
      activePolicy: {
        liveAdsEnabled: configDetails.config.liveAdsEnabled,
        rewardedUrgencyBoostEnabled: configDetails.config.rewardedUrgencyBoostEnabled,
        configuredAdUnitSuffix: env.admob.rewardedAdUnitId.slice(-10),
        clickTriggeredRefreshAllowed: false
      },
      limitations: [
        'Client impression, click, and eCPM analytics are not fabricated locally; only verified server-side rewarded boost transactions and configuration telemetry are reported from PostgreSQL.',
        'Click-triggered ad refresh is strictly disallowed in Admin Web and Android to uphold AdMob policy compliance.'
      ]
    });
  })
);

router.get(
  '/infrastructure',
  requireAdminPermission(ADMIN_PERMISSIONS.VIEW_INFRASTRUCTURE),
  asyncHandler(async (_req, res) => {
    const dbStart = Date.now();
    let dbConnected = false;
    let dbSizeBytes = null;
    let appliedMigrations = [];
    let migrationsAvailable = false;
    let migrationFiles = [];
    let tableCounts = null;
    let tableCountsAvailable = false;
    let appMetrics = null;
    let appMetricsAvailable = false;
    let pdfPageMetricsAvailable = false;

    try {
      await query('SELECT 1');
      dbConnected = true;

      const [countsRes, migRes] = await Promise.all([
        query(`
          SELECT
            (SELECT COUNT(*)::int FROM users WHERE account_status <> 'DELETED') AS users,
            (SELECT COUNT(*)::int FROM assistance_requests) AS requests,
            (SELECT COUNT(*)::int FROM documents) AS documents,
            (SELECT COUNT(*)::int FROM contact_consents) AS consents,
            (SELECT COUNT(*)::int FROM user_reports) AS reports,
            (SELECT COUNT(*)::int FROM audit_events) AS audits
        `).catch(() => null),
        query(`SELECT version, applied_at FROM schema_migrations ORDER BY version ASC`).catch(() => null)
      ]);

      if (countsRes?.rows?.[0]) {
        const c = countsRes.rows[0];
        tableCounts = {
          users: c.users,
          assistanceRequests: c.requests,
          documents: c.documents,
          contactConsents: c.consents,
          userReports: c.reports,
          auditEvents: c.audits
        };
        tableCountsAvailable = true;
      }

      if (migRes?.rows) {
        migrationsAvailable = true;
        appliedMigrations = migRes.rows.map((m) => ({
          version: m.version,
          appliedAt: m.applied_at ? new Date(m.applied_at).getTime() : null
        }));
      }

      try {
        const sizeRes = await query(`SELECT pg_database_size(current_database())::bigint AS size_bytes`);
        const rawSize = sizeRes.rows[0]?.size_bytes;
        dbSizeBytes = rawSize !== undefined && rawSize !== null ? Number(rawSize) : null;
      } catch {
        dbSizeBytes = null;
      }

      // Query documents attachment breakdown cleanly; degrade gracefully if Migration 004 columns
      // (such as pdf_page_count) have not been applied yet.
      let docRow = null;
      try {
        const docStatsRes = await query(`
          SELECT COUNT(*)::int AS total_files,
                 COUNT(*) FILTER (WHERE LOWER(mime_type) <> 'application/pdf')::int AS image_files,
                 COUNT(*) FILTER (WHERE LOWER(mime_type) = 'application/pdf')::int AS pdf_files,
                 COALESCE(SUM(CASE WHEN LOWER(mime_type) = 'application/pdf' THEN COALESCE(pdf_page_count, 1) ELSE 0 END), 0)::int AS total_pdf_pages,
                 COALESCE(SUM(size_bytes), 0)::bigint AS total_bytes,
                 COUNT(*) FILTER (WHERE created_at >= NOW() - INTERVAL '24 hours')::int AS uploads_last_24h,
                 COUNT(*) FILTER (WHERE storage_provider = 'cloudinary')::int AS cloudinary_files,
                 COUNT(*) FILTER (WHERE storage_provider = 'local_private')::int AS local_private_files,
                 COUNT(*) FILTER (WHERE storage_provider = 'oracle_s3')::int AS oracle_s3_files
          FROM documents
        `);
        docRow = docStatsRes.rows[0] || null;
        pdfPageMetricsAvailable = Boolean(docRow);
      } catch {
        try {
          const legacyDocStatsRes = await query(`
            SELECT COUNT(*)::int AS total_files,
                   COUNT(*) FILTER (WHERE LOWER(mime_type) <> 'application/pdf')::int AS image_files,
                   COUNT(*) FILTER (WHERE LOWER(mime_type) = 'application/pdf')::int AS pdf_files,
                   COALESCE(SUM(size_bytes), 0)::bigint AS total_bytes,
                   COUNT(*) FILTER (WHERE created_at >= NOW() - INTERVAL '24 hours')::int AS uploads_last_24h,
                   COUNT(*) FILTER (WHERE storage_provider = 'cloudinary')::int AS cloudinary_files,
                   COUNT(*) FILTER (WHERE storage_provider = 'local_private')::int AS local_private_files,
                   COUNT(*) FILTER (WHERE storage_provider = 'oracle_s3')::int AS oracle_s3_files
            FROM documents
          `);
          docRow = legacyDocStatsRes.rows[0] || null;
          pdfPageMetricsAvailable = false;
        } catch {
          docRow = null;
        }
      }

      if (docRow) {
        let failedUploadsLast7d = null;
        try {
          const failedUploadRes = await query(`
            SELECT COUNT(*)::int AS failed_count
            FROM audit_events
            WHERE event_type ILIKE '%UPLOAD_FAILED%'
              AND created_at >= NOW() - INTERVAL '7 days'
          `);
          failedUploadsLast7d = failedUploadRes.rows[0]?.failed_count ?? 0;
        } catch {
          failedUploadsLast7d = null;
        }

        appMetricsAvailable = true;
        appMetrics = {
          totalFiles: docRow.total_files,
          imageFiles: docRow.image_files,
          pdfFiles: docRow.pdf_files,
          totalPdfPages: pdfPageMetricsAvailable ? docRow.total_pdf_pages : null,
          totalTrackedBytes: Number(docRow.total_bytes || 0),
          uploadsLast24h: docRow.uploads_last_24h,
          failedUploadsLast7d,
          byProvider: {
            cloudinary: docRow.cloudinary_files,
            localPrivate: docRow.local_private_files,
            oracleS3: docRow.oracle_s3_files
          }
        };
      }
    } catch {
      dbConnected = false;
    }

    const dbLatencyMs = Date.now() - dbStart;

    try {
      migrationFiles = (await fs.readdir(migrationsDir))
        .filter((f) => f.endsWith('.sql'))
        .sort();
    } catch {
      migrationFiles = [];
    }

    const [cloudinarySummary, thresholdsData] = await Promise.all([
      getCloudinaryStorageSummary(),
      getOpsThresholds()
    ]);

    const runtime = getRuntimeTelemetry();
    const appliedSet = new Set(appliedMigrations.map((m) => m.version));

    res.json({
      endpointSupported: true,
      backend: {
        status: dbConnected ? 'ok' : 'degraded',
        service: 'shyaam-api',
        version: '1.0.0',
        nodeEnv: env.nodeEnv,
        isRender: env.isRender,
        backendTelemetryAvailable: true,
        ...runtime
      },
      database: {
        provider: 'PostgreSQL / Neon',
        connected: dbConnected,
        latencyMs: dbLatencyMs,
        sizeBytes: dbSizeBytes,
        sizeAvailable: dbSizeBytes !== null,
        tableCounts,
        tableCountsAvailable,
        migrationsAvailable,
        appliedMigrations,
        availableMigrationFiles: migrationFiles,
        pendingMigrationFiles: migrationsAvailable
          ? migrationFiles.filter((file) => !appliedSet.has(file))
          : []
      },
      storage: {
        providerSummary: cloudinarySummary,
        appMetricsAvailable,
        pdfPageMetricsAvailable,
        appMetrics,
        internalWarningPolicy: evaluateCloudinaryWarningPolicy({
          providerSummary: cloudinarySummary,
          appMetrics,
          opsThresholds: thresholdsData.thresholds
        })
      },
      thresholdsAvailable: true,
      thresholds: thresholdsData.thresholds,
      thresholdsUpdatedAt: thresholdsData.updatedAt
    });
  })
);

router.patch(
  '/infrastructure/thresholds',
  requireAdminPermission(ADMIN_PERMISSIONS.EDIT_THRESHOLDS),
  asyncHandler(async (req, res) => {
    const patch = opsThresholdsPatchSchema.parse(req.body);
    const outcome = await updateOpsThresholds(patch);

    await recordAuditEvent({
      actorId: req.user.id,
      actorRole: req.user.adminRole || 'ADMIN',
      eventType: 'ADMIN_UPDATED_OPS_THRESHOLDS',
      targetType: 'remote_config',
      targetId: 'ops_thresholds',
      metadata: {
        previous: outcome.previous,
        next: outcome.thresholds
      },
      ipAddress: req.ip
    });

    res.json({
      thresholds: outcome.thresholds,
      updatedAt: outcome.updatedAt
    });
  })
);

router.get(
  '/system-config',
  requireAdminPermission(ADMIN_PERMISSIONS.VIEW_AUDIT_LOGS),
  asyncHandler(async (_req, res) => {
    const [adsDetails, thresholdsData] = await Promise.all([
      getAdsRemoteConfigDetails(),
      getOpsThresholds()
    ]);

    res.json({
      runtime: {
        nodeEnv: env.nodeEnv,
        isRender: env.isRender,
        uploadsEnabled: env.uploadsEnabled,
        storageMode: env.storageMode,
        maxUploadBytes: env.maxUploadBytes,
        maxAttachmentsPerRequest: env.maxAttachmentsPerRequest,
        maxImagesPerRequest: env.maxImagesPerRequest,
        maxPdfsPerRequest: env.maxPdfsPerRequest,
        maxPdfPages: env.maxPdfPages,
        cloudinaryUploadPreset: env.cloudinary.uploadPreset,
        cloudinaryFolder: env.cloudinary.folder
      },
      adsConfig: {
        ...adsDetails.config,
        version: adsDetails.version,
        updatedAt: adsDetails.updatedAt
      },
      opsThresholds: thresholdsData.thresholds
    });
  })
);

export default router;
