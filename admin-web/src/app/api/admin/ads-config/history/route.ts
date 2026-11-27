import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';
import type { AdConfigHistoryEntry } from '@/types/admin';

export async function GET() {
  const result = await callBackendAdminJson<{ items: AdConfigHistoryEntry[] }>(
    '/v1/admin/ads-config/history',
    { requiredPermission: 'view_ads' }
  );
  return toBffJsonResponse(result);
}
