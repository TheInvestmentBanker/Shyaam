import { NextResponse } from 'next/server';
import { z } from 'zod';
import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';
import type { UserDetailResponse } from '@/types/admin';

const uuidSchema = z.string().uuid();

export async function GET(
  _request: Request,
  context: { params: Promise<{ id: string }> }
) {
  const { id } = await context.params;
  if (!uuidSchema.safeParse(id).success) {
    return NextResponse.json(
      { error: { code: 'INVALID_ID', message: 'Invalid user identifier.' } },
      { status: 400 }
    );
  }

  const result = await callBackendAdminJson<UserDetailResponse>(
    `/v1/admin/users/${id}/detail`,
    { requiredPermission: 'view_users' }
  );
  return toBffJsonResponse(result);
}
