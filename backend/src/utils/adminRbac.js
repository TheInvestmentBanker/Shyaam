export const ADMIN_ROLES = Object.freeze([
  'SUPER_ADMIN',
  'MODERATOR',
  'OPERATIONS',
  'DEVELOPER'
]);

export const ADMIN_ROLE_SET = new Set(ADMIN_ROLES);

export const ADMIN_PERMISSIONS = Object.freeze({
  VIEW_OVERVIEW: 'view_overview',
  VIEW_REQUESTS: 'view_requests',
  MODERATE_REQUESTS: 'moderate_requests',
  INSPECT_BILL_DOCUMENTS: 'inspect_bill_documents',
  VIEW_REPORTS: 'view_reports',
  MANAGE_REPORTS: 'manage_reports',
  VIEW_USERS: 'view_users',
  MANAGE_USER_STATUS: 'manage_user_status',
  DELETE_USERS: 'delete_users',
  VIEW_ADS: 'view_ads',
  EDIT_ADS: 'edit_ads',
  VIEW_INFRASTRUCTURE: 'view_infrastructure',
  EDIT_THRESHOLDS: 'edit_thresholds',
  VIEW_AUDIT_LOGS: 'view_audit_logs',
  MANAGE_ADMIN_ROLES: 'manage_admin_roles'
});

const ROLE_PERMISSION_MAP = Object.freeze({
  SUPER_ADMIN: new Set(Object.values(ADMIN_PERMISSIONS)),
  MODERATOR: new Set([
    ADMIN_PERMISSIONS.VIEW_OVERVIEW,
    ADMIN_PERMISSIONS.VIEW_REQUESTS,
    ADMIN_PERMISSIONS.MODERATE_REQUESTS,
    ADMIN_PERMISSIONS.INSPECT_BILL_DOCUMENTS,
    ADMIN_PERMISSIONS.VIEW_REPORTS,
    ADMIN_PERMISSIONS.MANAGE_REPORTS,
    ADMIN_PERMISSIONS.VIEW_USERS,
    ADMIN_PERMISSIONS.MANAGE_USER_STATUS
  ]),
  OPERATIONS: new Set([
    ADMIN_PERMISSIONS.VIEW_OVERVIEW,
    ADMIN_PERMISSIONS.VIEW_REQUESTS,
    ADMIN_PERMISSIONS.MODERATE_REQUESTS,
    ADMIN_PERMISSIONS.INSPECT_BILL_DOCUMENTS,
    ADMIN_PERMISSIONS.VIEW_REPORTS,
    ADMIN_PERMISSIONS.MANAGE_REPORTS,
    ADMIN_PERMISSIONS.VIEW_USERS,
    ADMIN_PERMISSIONS.MANAGE_USER_STATUS,
    ADMIN_PERMISSIONS.VIEW_ADS,
    ADMIN_PERMISSIONS.EDIT_ADS,
    ADMIN_PERMISSIONS.VIEW_INFRASTRUCTURE,
    ADMIN_PERMISSIONS.EDIT_THRESHOLDS,
    ADMIN_PERMISSIONS.VIEW_AUDIT_LOGS
  ]),
  DEVELOPER: new Set([
    ADMIN_PERMISSIONS.VIEW_OVERVIEW,
    ADMIN_PERMISSIONS.VIEW_REQUESTS,
    ADMIN_PERMISSIONS.VIEW_REPORTS,
    ADMIN_PERMISSIONS.VIEW_ADS,
    ADMIN_PERMISSIONS.VIEW_INFRASTRUCTURE,
    ADMIN_PERMISSIONS.VIEW_AUDIT_LOGS
  ])
});

/**
 * Resolves the authoritative server-side administrator role.
 * Preserves full access for existing `is_admin = TRUE` accounts whose granular
 * `admin_role` has not yet been narrowed by defaulting them to `SUPER_ADMIN`.
 */
export function resolveAdminRole({ isAdmin, adminRole = null, fallbackRole = null } = {}) {
  if (!isAdmin) return null;
  const candidate = String(adminRole || fallbackRole || '').trim().toUpperCase();
  if (ADMIN_ROLE_SET.has(candidate)) {
    return candidate;
  }
  return 'SUPER_ADMIN';
}

export function hasAdminPermission(role, permission) {
  if (!role || !ADMIN_ROLE_SET.has(role)) return false;
  return ROLE_PERMISSION_MAP[role]?.has(permission) || false;
}

export function canAccessDocumentAsAdmin(user) {
  if (!user?.is_admin && !user?.isAdmin) return false;
  const role = resolveAdminRole({
    isAdmin: Boolean(user.is_admin ?? user.isAdmin),
    adminRole: user.adminRole ?? user.admin_role ?? null
  });
  return hasAdminPermission(role, ADMIN_PERMISSIONS.INSPECT_BILL_DOCUMENTS);
}

export function canModifyUserSafetyStatus({ actorRole, targetIsAdmin, targetAdminRole }) {
  if (!hasAdminPermission(actorRole, ADMIN_PERMISSIONS.MANAGE_USER_STATUS)) {
    return false;
  }
  const normalizedTargetRole = resolveAdminRole({
    isAdmin: targetIsAdmin,
    adminRole: targetAdminRole
  });
  if (normalizedTargetRole === 'SUPER_ADMIN' && actorRole !== 'SUPER_ADMIN') {
    return false;
  }
  return true;
}
