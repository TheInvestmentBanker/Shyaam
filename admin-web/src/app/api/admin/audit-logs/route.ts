import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';
import type { AuditEventItem } from '@/types/admin';

export async function GET(request: Request) {
  const params = new URLSearchParams();
  const { searchParams } = new URL(request.url);
  const targetType = searchParams.get('targetType')?.trim();
  const eventType = searchParams.get('eventType')?.trim();
  if (targetType) params.set('targetType', targetType);
  if (eventType) params.set('eventType', eventType);
  const qs = params.toString() ? `?${params.toString()}` : '';

  const result = await callBackendAdminJson<{ items: AuditEventItem[] }>(
    `/v1/admin/audit-logs${qs}`,
    { requiredPermission: 'view_audit_logs' }
  );
  return toBffJsonResponse(result);
}
