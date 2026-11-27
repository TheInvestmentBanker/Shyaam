import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';
import type { AdsAnalyticsSummary } from '@/types/admin';

export async function GET() {
  const result = await callBackendAdminJson<AdsAnalyticsSummary>('/v1/admin/ads-analytics', {
    requiredPermission: 'view_ads',
  });
  return toBffJsonResponse(result);
}
