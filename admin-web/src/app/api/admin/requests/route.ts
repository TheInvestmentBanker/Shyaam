import { NextResponse } from 'next/server';
import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';
import type { AssistanceRequestItem } from '@/types/admin';

const ALLOWED_MODERATION_FILTERS = new Set([
  'PENDING_REVIEW',
  'APPROVED',
  'REJECTED',
  'NEEDS_CHANGES',
]);

export async function GET(request: Request) {
  const { searchParams } = new URL(request.url);
  const rawFilter = searchParams.get('moderationStatus')?.toUpperCase().trim() || '';

  if (rawFilter && rawFilter !== 'ALL' && !ALLOWED_MODERATION_FILTERS.has(rawFilter)) {
    return NextResponse.json(
      { error: { code: 'INVALID_FILTER', message: 'Invalid moderationStatus filter.' } },
      { status: 400 }
    );
  }

  const queryString =
    rawFilter && rawFilter !== 'ALL'
      ? `?moderationStatus=${encodeURIComponent(rawFilter)}`
      : '';

  const result = await callBackendAdminJson<{ items: AssistanceRequestItem[] }>(
    `/v1/admin/requests${queryString}`,
    { requiredPermission: 'view_requests' }
  );
  return toBffJsonResponse(result);
}
