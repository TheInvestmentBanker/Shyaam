import { NextResponse } from 'next/server';
import { checkBackendHealth } from '@/lib/backend-client';

export async function GET() {
  const backend = await checkBackendHealth();
  return NextResponse.json(
    {
      status: backend.reachable && backend.status === 'ok' ? 'ok' : 'degraded',
      service: 'shyaam-admin-web',
      backend,
      timestamp: new Date().toISOString(),
    },
    {
      status: 200,
      headers: {
        'Cache-Control': 'no-store',
      },
    }
  );
}
