import { NextResponse } from 'next/server';
import { z } from 'zod';
import { verifySameOriginRequest } from '@/lib/csrf';
import { attachSessionCookie, loginAdminWithBackend } from '@/lib/backend-client';

const loginSchema = z.object({
  email: z.string().trim().email('Please enter a valid administrator email address.'),
  password: z.string().min(1, 'Password is required.').max(128),
});

export async function POST(request: Request) {
  const csrfFailure = verifySameOriginRequest(request);
  if (csrfFailure) return csrfFailure;

  let body: unknown;
  try {
    body = await request.json();
  } catch {
    return NextResponse.json(
      { error: { code: 'INVALID_JSON', message: 'Invalid request body.' } },
      { status: 400 }
    );
  }

  const parsed = loginSchema.safeParse(body);
  if (!parsed.success) {
    return NextResponse.json(
      {
        error: {
          code: 'VALIDATION_ERROR',
          message: parsed.error.issues[0]?.message || 'Invalid credentials format.',
          details: parsed.error.issues.map((issue) => ({
            field: issue.path.join('.'),
            message: issue.message,
          })),
        },
      },
      { status: 400 }
    );
  }

  const result = await loginAdminWithBackend(parsed.data.email, parsed.data.password);
  if (!result.ok) {
    return NextResponse.json({ error: result.error }, { status: result.status });
  }

  const response = NextResponse.json(
    {
      authenticated: true,
      user: result.user,
    },
    {
      status: 200,
      headers: { 'Cache-Control': 'private, no-store' },
    }
  );
  return attachSessionCookie(response, result.sealedCookie);
}
