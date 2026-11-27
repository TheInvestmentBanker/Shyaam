import { NextResponse } from 'next/server';
import { z } from 'zod';
import { verifySameOriginRequest } from '@/lib/csrf';
import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';

const uuidSchema = z.string().uuid();
const moderateSchema = z.object({
  decision: z.enum(['PENDING_REVIEW', 'APPROVED', 'REJECTED', 'NEEDS_CHANGES']),
  note: z.string().trim().max(500).optional(),
});

export async function POST(
  request: Request,
  context: { params: Promise<{ id: string }> }
) {
  const csrfFailure = verifySameOriginRequest(request);
  if (csrfFailure) return csrfFailure;

  const { id } = await context.params;
  if (!uuidSchema.safeParse(id).success) {
    return NextResponse.json(
      { error: { code: 'INVALID_ID', message: 'Invalid request identifier.' } },
      { status: 400 }
    );
  }

  let body: unknown;
  try {
    body = await request.json();
  } catch {
    return NextResponse.json(
      { error: { code: 'INVALID_JSON', message: 'Invalid request payload.' } },
      { status: 400 }
    );
  }

  const parsed = moderateSchema.safeParse(body);
  if (!parsed.success) {
    return NextResponse.json(
      {
        error: {
          code: 'VALIDATION_ERROR',
          message: parsed.error.issues[0]?.message || 'Invalid moderation payload.',
        },
      },
      { status: 400 }
    );
  }

  const result = await callBackendAdminJson(`/v1/admin/requests/${id}/moderate`, {
    method: 'POST',
    requiredPermission: 'moderate_requests',
    body: {
      decision: parsed.data.decision,
      ...(parsed.data.note ? { note: parsed.data.note } : {}),
    },
  });
  return toBffJsonResponse(result);
}
