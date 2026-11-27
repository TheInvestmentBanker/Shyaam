import { NextResponse } from 'next/server';
import { z } from 'zod';
import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';
import type { ModerationDecisionRecord } from '@/types/admin';

const uuidSchema = z.string().uuid();

export async function GET(
  _request: Request,
  context: { params: Promise<{ id: string }> }
) {
  const { id } = await context.params;
  if (!uuidSchema.safeParse(id).success) {
    return NextResponse.json(
      { error: { code: 'INVALID_ID', message: 'Invalid request identifier.' } },
      { status: 400 }
    );
  }

  const result = await callBackendAdminJson<{ items: ModerationDecisionRecord[] }>(
    `/v1/admin/requests/${id}/moderation-history`,
    { requiredPermission: 'view_requests' }
  );
  return toBffJsonResponse(result);
}
