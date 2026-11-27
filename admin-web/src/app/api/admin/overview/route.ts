import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';
import type { OperationalAlert, OverviewMetrics } from '@/types/admin';

export async function GET() {
  const result = await callBackendAdminJson<{
    metrics: OverviewMetrics;
    operationalAlerts?: OperationalAlert[];
  }>('/v1/admin/overview', {
    requiredPermission: 'view_overview',
  });
  return toBffJsonResponse(result);
}
