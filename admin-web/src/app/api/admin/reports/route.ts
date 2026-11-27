import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';
import type { SafetyReportItem } from '@/types/admin';

export async function GET() {
  const result = await callBackendAdminJson<{ items: SafetyReportItem[] }>('/v1/admin/reports', {
    requiredPermission: 'view_reports',
  });
  return toBffJsonResponse(result);
}
