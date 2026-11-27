import { NextResponse } from 'next/server';
import { getCurrentAdminSession } from '@/lib/backend-client';

export async function GET() {
  const session = await getCurrentAdminSession();
  if (!session) {
    return NextResponse.json(
      { authenticated: false, user: null },
      { status: 200, headers: { 'Cache-Control': 'private, no-store' } }
    );
  }

  return NextResponse.json(
    { authenticated: true, user: session.user },
    { status: 200, headers: { 'Cache-Control': 'private, no-store' } }
  );
}
