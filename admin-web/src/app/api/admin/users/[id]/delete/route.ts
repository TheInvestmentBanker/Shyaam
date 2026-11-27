import { NextResponse } from 'next/server';
import { z } from 'zod';
import { verifySameOriginRequest } from '@/lib/csrf';
import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';

const uuidSchema = z.string().uuid();
const deleteUserSchema = z.object({
  confirmText: z.literal('DELETE'),
  reason: z.string().trim().min(5, 'Provide a reason (at least 5 characters).').max(500),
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
      { error: { code: 'INVALID_ID', message: 'Invalid user identifier.' } },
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

  const parsed = deleteUserSchema.safeParse(body);
  if (!parsed.success) {
    return NextResponse.json(
      {
        error: {
          code: 'VALIDATION_ERROR',
          message: parsed.error.issues[0]?.message || 'Type DELETE and provide a clear reason.',
        },
      },
      { status: 400 }
    );
  }

  const result = await callBackendAdminJson(`/v1/admin/users/${id}/delete`, {
    method: 'POST',
    requiredPermission: 'delete_users',
    body: parsed.data,
  });
  return toBffJsonResponse(result);
}
