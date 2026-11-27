import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';
import type { AdminUser } from '@/types/admin';

export async function GET() {
  const result = await callBackendAdminJson<{ items: AdminUser[] }>('/v1/admin/users', {
    requiredPermission: 'view_users',
  });
  return toBffJsonResponse(result);
}
