import { NextResponse } from 'next/server';
import { verifySameOriginRequest } from '@/lib/csrf';
import {
  clearSessionCookie,
  getCurrentAdminSession,
  logoutFromBackend,
} from '@/lib/backend-client';

export async function POST(request: Request) {
  const csrfFailure = verifySameOriginRequest(request);
  if (csrfFailure) return csrfFailure;

  const session = await getCurrentAdminSession();
  if (session?.refreshToken) {
    await logoutFromBackend(session.refreshToken);
  }

  const response = NextResponse.json(
    { success: true },
    { status: 200, headers: { 'Cache-Control': 'private, no-store' } }
  );
  return clearSessionCookie(response);
}
