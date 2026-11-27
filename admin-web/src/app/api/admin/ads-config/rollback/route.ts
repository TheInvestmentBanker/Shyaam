import { NextResponse } from 'next/server';
import { z } from 'zod';
import { verifySameOriginRequest } from '@/lib/csrf';
import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';
import type { AdsRemoteConfig } from '@/types/admin';

const rollbackSchema = z.object({
  auditEventId: z.string().uuid(),
  reason: z.string().trim().min(3, 'Provide a brief rollback reason.').max(300),
});

export async function POST(request: Request) {
  const csrfFailure = verifySameOriginRequest(request);
  if (csrfFailure) return csrfFailure;

  let body: unknown;
  try {
    body = await request.json();
  } catch {
    return NextResponse.json(
      { error: { code: 'INVALID_JSON', message: 'Invalid request payload.' } },
      { status: 400 }
    );
  }

  const parsed = rollbackSchema.safeParse(body);
  if (!parsed.success) {
    return NextResponse.json(
      {
        error: {
          code: 'VALIDATION_ERROR',
          message: parsed.error.issues[0]?.message || 'Invalid rollback request.',
        },
      },
      { status: 400 }
    );
  }

  const result = await callBackendAdminJson<{
    config: AdsRemoteConfig;
    rolledBackFromAuditId: string;
  }>('/v1/admin/ads-config/rollback', {
    method: 'POST',
    requiredPermission: 'edit_ads',
    body: parsed.data,
  });
  return toBffJsonResponse(result);
}
