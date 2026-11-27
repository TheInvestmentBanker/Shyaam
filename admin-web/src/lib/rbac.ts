import type { AdminRole, AdminUser } from '@/types/admin';

export const ADMIN_ROLES: readonly AdminRole[] = [
  'SUPER_ADMIN',
  'MODERATOR',
  'OPERATIONS',
  'DEVELOPER',
] as const;

export const ADMIN_ROLE_LABELS: Record<AdminRole, string> = {
  SUPER_ADMIN: 'Super Admin',
  MODERATOR: 'Moderator',
  OPERATIONS: 'Operations',
  DEVELOPER: 'Developer',
};

export type AdminPermission =
  | 'view_overview'
  | 'view_requests'
  | 'moderate_requests'
  | 'inspect_bill_documents'
  | 'view_reports'
  | 'manage_reports'
  | 'view_users'
  | 'manage_user_status'
  | 'delete_users'
  | 'view_ads'
  | 'edit_ads'
  | 'view_infrastructure'
  | 'edit_thresholds'
  | 'view_audit_logs'
  | 'manage_admin_roles';

const ROLE_PERMISSIONS: Record<AdminRole, ReadonlySet<AdminPermission>> = {
  SUPER_ADMIN: new Set<AdminPermission>([
    'view_overview',
    'view_requests',
    'moderate_requests',
    'inspect_bill_documents',
    'view_reports',
    'manage_reports',
    'view_users',
    'manage_user_status',
    'delete_users',
    'view_ads',
    'edit_ads',
    'view_infrastructure',
    'edit_thresholds',
    'view_audit_logs',
    'manage_admin_roles',
  ]),
  MODERATOR: new Set<AdminPermission>([
    'view_overview',
    'view_requests',
    'moderate_requests',
    'inspect_bill_documents',
    'view_reports',
    'manage_reports',
    'view_users',
    'manage_user_status',
  ]),
  OPERATIONS: new Set<AdminPermission>([
    'view_overview',
    'view_requests',
    'moderate_requests',
    'inspect_bill_documents',
    'view_reports',
    'manage_reports',
    'view_users',
    'manage_user_status',
    'view_ads',
    'edit_ads',
    'view_infrastructure',
    'edit_thresholds',
    'view_audit_logs',
  ]),
  DEVELOPER: new Set<AdminPermission>([
    'view_overview',
    'view_requests',
    'view_reports',
    'view_ads',
    'view_infrastructure',
    'view_audit_logs',
  ]),
};

/**
 * Resolves the effective admin role for a verified administrator user.
 * Preserves legacy `isAdmin = true` accounts with no explicit `adminRole`
 * claim as `SUPER_ADMIN` so existing Super Admin access never breaks.
 */
export function resolveAdminRole(user: Pick<AdminUser, 'isAdmin' | 'adminRole' | 'roles'> | null | undefined): AdminRole | null {
  if (!user) return null;
  const isAdmin = Boolean(user.isAdmin || user.roles?.includes('ADMIN'));
  if (!isAdmin) return null;
  const candidate = user.adminRole ? String(user.adminRole).toUpperCase() : '';
  if ((ADMIN_ROLES as readonly string[]).includes(candidate)) {
    return candidate as AdminRole;
  }
  return 'SUPER_ADMIN';
}

export function hasAdminPermission(
  role: AdminRole | null | undefined,
  permission: AdminPermission
): boolean {
  if (!role) return false;
  return ROLE_PERMISSIONS[role]?.has(permission) ?? false;
}

export function canAccessAdminRoute(
  role: AdminRole | null | undefined,
  pathname: string
): boolean {
  if (!role) return false;
  if (pathname.startsWith('/requests')) return hasAdminPermission(role, 'view_requests');
  if (pathname.startsWith('/reports')) return hasAdminPermission(role, 'view_reports');
  if (pathname.startsWith('/users')) return hasAdminPermission(role, 'view_users');
  if (pathname.startsWith('/ad-config')) return hasAdminPermission(role, 'view_ads');
  if (pathname.startsWith('/infrastructure')) return hasAdminPermission(role, 'view_infrastructure');
  if (pathname.startsWith('/audit-logs')) return hasAdminPermission(role, 'view_audit_logs');
  return hasAdminPermission(role, 'view_overview');
}
