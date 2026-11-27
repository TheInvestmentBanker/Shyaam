import express from 'express';
import { z } from 'zod';
import { query, withTransaction } from '../../db/pool.js';
import { env } from '../../config/env.js';
import { hashPassword, verifyPassword, sha256Hex, generateOpaqueToken } from '../../utils/password.js';
import { signAccessToken, requireAuth } from '../../middleware/auth.js';
import { authRateLimiter } from '../../middleware/rateLimiter.js';
import { AppError, asyncHandler } from '../../middleware/errorHandler.js';
import { formatUserSelf } from '../../utils/mappers.js';
import { recordAuditEvent } from '../../services/auditService.js';
import { deletePrivateDocument } from '../../services/storageService.js';
import { resolveLiveAdminRoleForRow } from '../../services/configService.js';

const router = express.Router();

const registerSchema = z.object({
  email: z.string().trim().email().max(160),
  mobileNumber: z.string().trim().min(7).max(20),
  password: z.string().min(8, 'Password must be at least 8 characters').max(128),
  fullName: z.string().trim().min(2).max(120),
  displayName: z.string().trim().min(2).max(80).optional(),
  city: z.string().trim().min(1).max(80),
  state: z.string().trim().min(1).max(80),
  acceptedTerms: z.literal(true, { error: 'You must accept the Terms and Privacy Policy.' }),
  deviceInfo: z.string().max(160).optional()
});

const loginSchema = z.object({
  email: z.string().trim().email(),
  password: z.string().min(1),
  deviceInfo: z.string().max(160).optional()
});

const refreshSchema = z.object({
  refreshToken: z.string().min(20),
  deviceInfo: z.string().max(160).optional()
});

const updateProfileSchema = z.object({
  fullName: z.string().trim().min(2).max(120).optional(),
  displayName: z.string().trim().min(2).max(80).optional(),
  mobileNumber: z.string().trim().min(7).max(20).optional(),
  city: z.string().trim().min(1).max(80).optional(),
  state: z.string().trim().min(1).max(80).optional(),
  publicVisibility: z.enum(['ANONYMOUS', 'FIRST_NAME_ONLY', 'PUBLIC_NAME']).optional(),
  recognitionPreference: z.enum(['PUBLIC_DISPLAY_NAME', 'ANONYMOUS', 'OPT_OUT']).optional()
});

const changePasswordSchema = z.object({
  currentPassword: z.string().min(1),
  newPassword: z.string().min(8).max(128)
});

const forgotPasswordSchema = z.object({
  email: z.string().trim().email()
});

const resetPasswordSchema = z.object({
  token: z.string().min(20),
  newPassword: z.string().min(8).max(128)
});

export const authSchemas = {
  registerSchema,
  loginSchema,
  refreshSchema,
  updateProfileSchema,
  changePasswordSchema,
  forgotPasswordSchema,
  resetPasswordSchema
};

async function issueSession(user, deviceInfo = null, dbClient = null) {
  const exec = dbClient ? (sql, params) => dbClient.query(sql, params) : query;
  const adminRole = await resolveLiveAdminRoleForRow(user);
  const enrichedUser = { ...user, adminRole, admin_role: adminRole };
  const accessToken = signAccessToken(enrichedUser);
  const rawRefreshToken = generateOpaqueToken(40);
  const refreshHash = sha256Hex(rawRefreshToken);
  const expiresAt = new Date(Date.now() + env.jwtRefreshExpiresDays * 24 * 60 * 60 * 1000);

  await exec(
    `INSERT INTO refresh_tokens (user_id, token_hash, device_info, expires_at)
     VALUES ($1, $2, $3, $4)`,
    [user.id, refreshHash, deviceInfo, expiresAt]
  );

  return {
    accessToken,
    refreshToken: rawRefreshToken,
    user: formatUserSelf(enrichedUser, adminRole)
  };
}

router.post('/register', authRateLimiter, asyncHandler(async (req, res) => {
  const input = registerSchema.parse(req.body);
  const normalizedEmail = input.email.toLowerCase();

  const existing = await query(`SELECT id FROM users WHERE LOWER(email) = $1`, [normalizedEmail]);
  if (existing.rows.length > 0) {
    throw new AppError(409, 'EMAIL_EXISTS', 'An account with this email already exists.');
  }

  const passwordHash = await hashPassword(input.password);
  const displayName = input.displayName || input.fullName.split(/\s+/)[0];

  const session = await withTransaction(async (client) => {
    // Public registration NEVER grants admin privileges (is_admin is always FALSE)
    const inserted = await client.query(
      `INSERT INTO users (email, mobile_number, password_hash, full_name, display_name, city, state, is_admin)
       VALUES ($1, $2, $3, $4, $5, $6, $7, FALSE)
       RETURNING id, email, mobile_number, full_name, display_name, city, state,
                 public_visibility, recognition_preference, is_admin, email_verified,
                 account_status, created_at`,
      [normalizedEmail, input.mobileNumber, passwordHash, input.fullName, displayName, input.city, input.state]
    );
    const user = inserted.rows[0];
    return issueSession(user, input.deviceInfo || null, client);
  });

  await recordAuditEvent({
    actorId: session.user.id,
    actorRole: 'USER',
    eventType: 'USER_REGISTERED',
    targetType: 'user',
    targetId: session.user.id,
    ipAddress: req.ip
  });

  res.status(201).json(session);
}));

router.post('/login', authRateLimiter, asyncHandler(async (req, res) => {
  const input = loginSchema.parse(req.body);
  const normalizedEmail = input.email.toLowerCase();

  const result = await query(
    `SELECT id, email, mobile_number, password_hash, full_name, display_name, city, state,
            public_visibility, recognition_preference, is_admin, email_verified,
            account_status, created_at
     FROM users
     WHERE LOWER(email) = $1`,
    [normalizedEmail]
  );

  const user = result.rows[0];
  if (!user || user.account_status === 'DELETED') {
    throw new AppError(401, 'INVALID_CREDENTIALS', 'Invalid email or password.');
  }
  if (user.account_status === 'SUSPENDED') {
    throw new AppError(403, 'ACCOUNT_SUSPENDED', 'This account has been suspended.');
  }

  const valid = await verifyPassword(user.password_hash, input.password);
  if (!valid) {
    throw new AppError(401, 'INVALID_CREDENTIALS', 'Invalid email or password.');
  }

  const session = await issueSession(user, input.deviceInfo || null);
  res.json(session);
}));

router.post('/refresh', authRateLimiter, asyncHandler(async (req, res) => {
  const input = refreshSchema.parse(req.body);
  const tokenHash = sha256Hex(input.refreshToken);

  const session = await withTransaction(async (client) => {
    const tokenRes = await client.query(
      `SELECT rt.id, rt.user_id, rt.expires_at, rt.revoked_at,
              u.id as u_id, u.email, u.mobile_number, u.full_name, u.display_name, u.city, u.state,
              u.public_visibility, u.recognition_preference, u.is_admin, u.email_verified,
              u.account_status, u.created_at
       FROM refresh_tokens rt
       JOIN users u ON u.id = rt.user_id
       WHERE rt.token_hash = $1
       FOR UPDATE`,
      [tokenHash]
    );
    const row = tokenRes.rows[0];
    if (!row) {
      throw new AppError(401, 'INVALID_REFRESH_TOKEN', 'Refresh token is invalid or expired.');
    }
    if (row.revoked_at) {
      // Stolen/replayed refresh token detection: revoke the user's entire active session chain.
      await client.query(
        `UPDATE refresh_tokens SET revoked_at = NOW() WHERE user_id = $1 AND revoked_at IS NULL`,
        [row.user_id]
      );
      return { reuseDetected: true, userId: row.user_id };
    }
    if (new Date(row.expires_at).getTime() <= Date.now()) {
      throw new AppError(401, 'INVALID_REFRESH_TOKEN', 'Refresh token is invalid or expired.');
    }
    if (row.account_status !== 'ACTIVE') {
      throw new AppError(403, 'ACCOUNT_INACTIVE', 'Account is not active.');
    }

    // Rotate refresh token (revoke old, issue new)
    await client.query(`UPDATE refresh_tokens SET revoked_at = NOW() WHERE id = $1`, [row.id]);
    return issueSession({ ...row, id: row.u_id }, input.deviceInfo || null, client);
  });

  if (session?.reuseDetected) {
    await recordAuditEvent({
      actorId: session.userId,
      actorRole: 'USER',
      eventType: 'REFRESH_TOKEN_REUSE_DETECTED',
      targetType: 'user',
      targetId: session.userId,
      ipAddress: req.ip
    });
    throw new AppError(
      401,
      'REFRESH_TOKEN_REUSED',
      'Session security check failed. All active sessions have been signed out; please sign in again.'
    );
  }

  res.json(session);
}));

router.post('/logout', asyncHandler(async (req, res) => {
  const refreshToken = req.body?.refreshToken;
  if (typeof refreshToken === 'string' && refreshToken.length >= 20) {
    await query(
      `UPDATE refresh_tokens SET revoked_at = NOW() WHERE token_hash = $1 AND revoked_at IS NULL`,
      [sha256Hex(refreshToken)]
    );
  }
  res.json({ success: true });
}));

router.post('/forgot-password', authRateLimiter, asyncHandler(async (req, res) => {
  const { email } = forgotPasswordSchema.parse(req.body);
  const normalizedEmail = email.toLowerCase();

  const userRes = await query(
    `SELECT id FROM users WHERE LOWER(email) = $1 AND account_status = 'ACTIVE'`,
    [normalizedEmail]
  );

  if (userRes.rows.length > 0) {
    const userId = userRes.rows[0].id;
    const rawToken = generateOpaqueToken(32);
    const tokenHash = sha256Hex(rawToken);
    const expiresAt = new Date(Date.now() + 60 * 60 * 1000); // 1 hour

    await query(
      `INSERT INTO auth_action_tokens (user_id, token_type, token_hash, expires_at)
       VALUES ($1, 'PASSWORD_RESET', $2, $3)`,
      [userId, tokenHash, expiresAt]
    );

    await recordAuditEvent({
      actorId: userId,
      actorRole: 'USER',
      eventType: 'PASSWORD_RESET_REQUESTED',
      targetType: 'user',
      targetId: userId,
      ipAddress: req.ip
    });
  }

  // Always return generic response to prevent email enumeration
  res.json({
    success: true,
    message: 'If an active account exists for this email, password recovery instructions have been recorded.'
  });
}));

router.post('/reset-password', authRateLimiter, asyncHandler(async (req, res) => {
  const input = resetPasswordSchema.parse(req.body);
  const tokenHash = sha256Hex(input.token);

  await withTransaction(async (client) => {
    const tokenRes = await client.query(
      `SELECT id, user_id, expires_at, used_at
       FROM auth_action_tokens
       WHERE token_hash = $1 AND token_type = 'PASSWORD_RESET'
       FOR UPDATE`,
      [tokenHash]
    );
    const row = tokenRes.rows[0];
    if (!row || row.used_at || new Date(row.expires_at).getTime() <= Date.now()) {
      throw new AppError(400, 'INVALID_RESET_TOKEN', 'Reset token is invalid or has expired.');
    }

    const newHash = await hashPassword(input.newPassword);
    await client.query(`UPDATE users SET password_hash = $1, updated_at = NOW() WHERE id = $2`, [
      newHash,
      row.user_id
    ]);
    await client.query(`UPDATE auth_action_tokens SET used_at = NOW() WHERE id = $1`, [row.id]);
    await client.query(`UPDATE refresh_tokens SET revoked_at = NOW() WHERE user_id = $1 AND revoked_at IS NULL`, [
      row.user_id
    ]);
  });

  res.json({ success: true, message: 'Password updated successfully. Please sign in.' });
}));

router.get('/me', requireAuth, asyncHandler(async (req, res) => {
  res.json({ user: formatUserSelf(req.user) });
}));

router.patch('/me', requireAuth, asyncHandler(async (req, res) => {
  const input = updateProfileSchema.parse(req.body);
  const updated = await query(
    `UPDATE users
     SET full_name = COALESCE($1, full_name),
         display_name = COALESCE($2, display_name),
         mobile_number = COALESCE($3, mobile_number),
         city = COALESCE($4, city),
         state = COALESCE($5, state),
         public_visibility = COALESCE($6, public_visibility),
         recognition_preference = COALESCE($7, recognition_preference),
         updated_at = NOW()
     WHERE id = $8
     RETURNING id, email, mobile_number, full_name, display_name, city, state,
               public_visibility, recognition_preference, is_admin, email_verified,
               account_status, created_at`,
    [
      input.fullName ?? null,
      input.displayName ?? null,
      input.mobileNumber ?? null,
      input.city ?? null,
      input.state ?? null,
      input.publicVisibility ?? null,
      input.recognitionPreference ?? null,
      req.user.id
    ]
  );

  res.json({ user: formatUserSelf(updated.rows[0]) });
}));

router.post('/change-password', requireAuth, authRateLimiter, asyncHandler(async (req, res) => {
  const input = changePasswordSchema.parse(req.body);
  const userRow = await query(`SELECT password_hash FROM users WHERE id = $1`, [req.user.id]);
  const valid = await verifyPassword(userRow.rows[0]?.password_hash, input.currentPassword);
  if (!valid) {
    throw new AppError(400, 'INVALID_CURRENT_PASSWORD', 'Current password is incorrect.');
  }

  const newHash = await hashPassword(input.newPassword);
  const newSession = await withTransaction(async (client) => {
    await client.query(`UPDATE users SET password_hash = $1, updated_at = NOW() WHERE id = $2`, [
      newHash,
      req.user.id
    ]);
    await client.query(`UPDATE refresh_tokens SET revoked_at = NOW() WHERE user_id = $1 AND revoked_at IS NULL`, [
      req.user.id
    ]);
    // Issue a fresh session for the active device while revoking all other devices
    return issueSession(req.user, req.body?.deviceInfo || null, client);
  });

  await recordAuditEvent({
    actorId: req.user.id,
    actorRole: req.user.is_admin ? 'ADMIN' : 'USER',
    eventType: 'PASSWORD_CHANGED',
    targetType: 'user',
    targetId: req.user.id,
    ipAddress: req.ip
  });

  res.json({
    success: true,
    message: 'Password updated successfully. Other active sessions were signed out.',
    accessToken: newSession.accessToken,
    refreshToken: newSession.refreshToken,
    user: newSession.user
  });
}));

router.delete('/me', requireAuth, asyncHandler(async (req, res) => {
  const anonymizedEmail = `deleted+${req.user.id}@deleted.shyaam.local`;
  const deletedPasswordHash = `deleted:${generateOpaqueToken(24)}`;

  const ownedDocs = await withTransaction(async (client) => {
    const docsRes = await client.query(
      `SELECT id, storage_provider, storage_key, attachment_kind,
              cloudinary_resource_type, cloudinary_delivery_type,
              cloudinary_master_key, cloudinary_display_key, cloudinary_thumbnail_key
       FROM documents
       WHERE owner_id = $1`,
      [req.user.id]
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
           account_status = 'DELETED',
           deleted_at = NOW(),
           updated_at = NOW()
       WHERE id = $3`,
      [anonymizedEmail, deletedPasswordHash, req.user.id]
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
      [req.user.id]
    );
    await client.query(`DELETE FROM documents WHERE owner_id = $1`, [req.user.id]);
    await client.query(
      `UPDATE contact_consents
       SET consent_status = 'REVOKED',
           shared_contact_detail = '',
           revoked_at = COALESCE(revoked_at, NOW())
       WHERE beneficiary_id = $1`,
      [req.user.id]
    );
    await client.query(`UPDATE refresh_tokens SET revoked_at = NOW() WHERE user_id = $1`, [req.user.id]);
    await client.query(`DELETE FROM auth_action_tokens WHERE user_id = $1`, [req.user.id]);
    await client.query(`DELETE FROM notifications WHERE user_id = $1`, [req.user.id]);
    await client.query(`DELETE FROM fcm_tokens WHERE user_id = $1`, [req.user.id]);
    return docsRes.rows;
  });

  // Delete physical private bill files outside transaction (best-effort)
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
    actorRole: 'USER',
    eventType: 'ACCOUNT_DELETED',
    targetType: 'user',
    targetId: req.user.id,
    metadata: { documentsRemoved: ownedDocs.length },
    ipAddress: req.ip
  });

  res.json({
    success: true,
    message: 'Your account, uploaded bill documents, and active consents have been permanently deleted.'
  });
}));

export default router;
