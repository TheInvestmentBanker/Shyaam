import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';
import type { SystemConfigOverview } from '@/types/admin';

export async function GET() {
  const result = await callBackendAdminJson<SystemConfigOverview>('/v1/admin/system-config', {
    requiredPermission: 'view_audit_logs',
  });
  return toBffJsonResponse(result);
}
