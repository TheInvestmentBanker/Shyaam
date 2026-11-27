import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';
import type { AdminUser } from '@/types/admin';

export async function GET() {
  const result = await callBackendAdminJson<{ items: AdminUser[] }>('/v1/admin/admin-accounts', {
    requiredPermission: 'manage_admin_roles',
  });
  return toBffJsonResponse(result);
}
