import { NextResponse } from 'next/server';
import { z } from 'zod';
import { verifySameOriginRequest } from '@/lib/csrf';
import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';

const uuidSchema = z.string().uuid();
const roleUpdateSchema = z.object({
  role: z.enum(['SUPER_ADMIN', 'MODERATOR', 'OPERATIONS', 'DEVELOPER']).nullable(),
  reason: z.string().trim().max(300).optional(),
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
      { error: { code: 'INVALID_ID', message: 'Invalid administrator identifier.' } },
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

  const parsed = roleUpdateSchema.safeParse(body);
  if (!parsed.success) {
    return NextResponse.json(
      {
        error: {
          code: 'VALIDATION_ERROR',
          message: parsed.error.issues[0]?.message || 'Invalid role assignment payload.',
        },
      },
      { status: 400 }
    );
  }

  const result = await callBackendAdminJson(`/v1/admin/admin-accounts/${id}/role`, {
    method: 'POST',
    requiredPermission: 'manage_admin_roles',
    body: parsed.data,
  });
  return toBffJsonResponse(result);
}
