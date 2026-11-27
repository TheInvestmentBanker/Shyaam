import jwt from 'jsonwebtoken';
import { env } from '../config/env.js';
import { query } from '../db/pool.js';
import { AppError } from './errorHandler.js';
import { hasAdminPermission } from '../utils/adminRbac.js';
import { resolveLiveAdminRoleForRow } from '../services/configService.js';

export function signAccessToken(user) {
  return jwt.sign(
    {
      sub: user.id,
      isAdmin: Boolean(user.is_admin),
      ...(user.adminRole ? { adminRole: user.adminRole } : {})
    },
    env.jwtAccessSecret,
    { expiresIn: env.jwtAccessExpiresIn }
  );
}

export function verifyAccessToken(token) {
  return jwt.verify(token, env.jwtAccessSecret);
}

async function resolveUserFromRequest(req) {
  const authHeader = req.headers.authorization;
  if (!authHeader || !authHeader.startsWith('Bearer ')) {
    return null;
  }
  const token = authHeader.slice(7).trim();
  if (!token) return null;

  let payload;
  try {
    payload = verifyAccessToken(token);
  } catch {
    throw new AppError(401, 'INVALID_TOKEN', 'Your session has expired. Please sign in again.');
  }

  const result = await query(
    `SELECT id, email, mobile_number, full_name, display_name, city, state,
            public_visibility, recognition_preference, is_admin, email_verified,
            account_status, created_at
     FROM users
     WHERE id = $1`,
    [payload.sub]
  );

  const user = result.rows[0];
  if (!user || user.account_status === 'DELETED') {
    throw new AppError(401, 'ACCOUNT_NOT_FOUND', 'Account is no longer active.');
  }
  if (user.account_status === 'SUSPENDED') {
    throw new AppError(403, 'ACCOUNT_SUSPENDED', 'Your account has been suspended. Contact support for review.');
  }
  user.adminRole = await resolveLiveAdminRoleForRow(user);
  user.admin_role = user.adminRole;
  return user;
}

export async function requireAuth(req, _res, next) {
  try {
    const user = await resolveUserFromRequest(req);
    if (!user) {
      return next(new AppError(401, 'AUTH_REQUIRED', 'Authentication is required to access this resource.'));
    }
    req.user = user;
    return next();
  } catch (err) {
    return next(err);
  }
}

export async function optionalAuth(req, _res, next) {
  try {
    const user = await resolveUserFromRequest(req);
    req.user = user;
    return next();
  } catch {
    req.user = null;
    return next();
  }
}

/**
 * Strictly server-enforced administrator authorization.
 * Always checks the live database `is_admin` flag — ordinary users can never self-elevate.
 */
export async function requireAdmin(req, _res, next) {
  try {
    const user = await resolveUserFromRequest(req);
    if (!user) {
      return next(new AppError(401, 'AUTH_REQUIRED', 'Authentication is required.'));
    }
    if (!user.is_admin) {
      return next(new AppError(403, 'ADMIN_REQUIRED', 'Administrator privileges are required.'));
    }
    req.user = user;
    return next();
  } catch (err) {
    return next(err);
  }
}

export function requireAdminPermission(permission) {
  return (req, _res, next) => {
    if (!req.user?.is_admin) {
      return next(new AppError(403, 'ADMIN_REQUIRED', 'Administrator privileges are required.'));
    }
    if (!hasAdminPermission(req.user.adminRole, permission)) {
      return next(
        new AppError(
          403,
          'ADMIN_FORBIDDEN',
          `Your administrator role (${req.user.adminRole || 'UNKNOWN'}) does not permit this operation.`
        )
      );
    }
    return next();
  };
}

export function requireAdminRole(...allowedRoles) {
  const allowedSet = new Set(allowedRoles);
  return (req, _res, next) => {
    if (!req.user?.is_admin) {
      return next(new AppError(403, 'ADMIN_REQUIRED', 'Administrator privileges are required.'));
    }
    if (!allowedSet.has(req.user.adminRole)) {
      return next(
        new AppError(
          403,
          'ADMIN_FORBIDDEN',
          `Administrator role ${allowedRoles.join(' or ')} is required for this action.`
        )
      );
    }
    return next();
  };
}
