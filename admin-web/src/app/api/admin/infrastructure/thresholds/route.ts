import { NextResponse } from 'next/server';
import { z } from 'zod';
import { verifySameOriginRequest } from '@/lib/csrf';
import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';
import type { OpsThresholds } from '@/types/admin';

const thresholdsPatchSchema = z
  .object({
    pendingModerationWarning: z.number().int().min(1).max(10000).optional(),
    openReportsWarning: z.number().int().min(1).max(10000).optional(),
    storageUsedMbWarning: z.number().int().min(10).max(1000000).optional(),
    storageObjectsWarning: z.number().int().min(10).max(1000000).optional(),
    monthlyBandwidthMbWarning: z.number().int().min(50).max(5000000).optional(),
  })
  .strict()
  .refine((v) => Object.keys(v).length > 0, {
    message: 'Provide at least one threshold value to update.',
  });

export async function PATCH(request: Request) {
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

  const parsed = thresholdsPatchSchema.safeParse(body);
  if (!parsed.success) {
    return NextResponse.json(
      {
        error: {
          code: 'VALIDATION_ERROR',
          message: parsed.error.issues[0]?.message || 'Invalid thresholds payload.',
        },
      },
      { status: 400 }
    );
  }

  const result = await callBackendAdminJson<{
    thresholds: OpsThresholds;
    updatedAt: number;
  }>('/v1/admin/infrastructure/thresholds', {
    method: 'PATCH',
    requiredPermission: 'edit_thresholds',
    body: parsed.data,
  });
  return toBffJsonResponse(result);
}
