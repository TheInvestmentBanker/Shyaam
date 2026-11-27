import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { AdminUser } from '@/types/admin';
import { ADMIN_SESSION_COOKIE_NAME, sealAdminSession } from '@/lib/session';
import { resetRefreshFlightCache } from '@/lib/backend-client';

const cookieJar = new Map<string, string>();

vi.mock('next/headers', () => ({
  cookies: async () => ({
    get(name: string) {
      const value = cookieJar.get(name);
      return value !== undefined ? { name, value } : undefined;
    },
  }),
}));

const ADMIN_USER: AdminUser = {
  id: '11111111-1111-4111-8111-111111111111',
  email: 'admin@shyaam.org',
  mobileNumber: '+919876543210',
  fullName: 'Asha Moderator',
  displayName: 'Asha',
  city: 'Jaipur',
  state: 'Rajasthan',
  publicVisibility: 'FIRST_NAME_ONLY',
  recognitionPreference: 'PUBLIC_DISPLAY_NAME',
  isAdmin: true,
  roles: ['DONOR', 'BENEFICIARY', 'ADMIN'],
  emailVerified: true,
  accountStatus: 'ACTIVE',
  createdAt: 1700000000000,
};

function makeJwt(expSecondsFromNow: number): string {
  const header = Buffer.from(JSON.stringify({ alg: 'HS256', typ: 'JWT' })).toString('base64url');
  const payload = Buffer.from(
    JSON.stringify({
      sub: ADMIN_USER.id,
      isAdmin: true,
      exp: Math.floor(Date.now() / 1000) + expSecondsFromNow,
    })
  ).toString('base64url');
  return `${header}.${payload}.sig`;
}

describe('BFF Route Handlers & Token Security', () => {
  beforeEach(() => {
    cookieJar.clear();
    resetRefreshFlightCache();
    vi.restoreAllMocks();
  });

  it('POST /api/auth/login sets HttpOnly cookie for verified admin and hides raw tokens', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          accessToken: makeJwt(900),
          refreshToken: 'raw-refresh-token-long-enough-12345',
          user: ADMIN_USER,
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      )
    );

    const { POST } = await import('@/app/api/auth/login/route');
    const req = new Request('http://localhost:3001/api/auth/login', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        host: 'localhost:3001',
        origin: 'http://localhost:3001',
      },
      body: JSON.stringify({ email: 'admin@shyaam.org', password: 'StrongPassword1!' }),
    });

    const res = await POST(req);
    expect(res.status).toBe(200);
    const json = await res.json();
    expect(json.authenticated).toBe(true);
    expect(json.user.email).toBe('admin@shyaam.org');
    expect(json.accessToken).toBeUndefined();
    expect(json.refreshToken).toBeUndefined();

    const setCookieHeader = res.headers.get('set-cookie') || '';
    expect(setCookieHeader).toContain(ADMIN_SESSION_COOKIE_NAME);
    expect(setCookieHeader.toLowerCase()).toContain('httponly');
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('POST /api/auth/login rejects non-admin accounts and revokes backend refresh token', async () => {
    const fetchMock = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            accessToken: makeJwt(900),
            refreshToken: 'non-admin-refresh-token-1234567890',
            user: { ...ADMIN_USER, isAdmin: false, roles: ['DONOR', 'BENEFICIARY'] },
          }),
          { status: 200 }
        )
      )
      .mockResolvedValueOnce(new Response(JSON.stringify({ success: true }), { status: 200 }));

    const { POST } = await import('@/app/api/auth/login/route');
    const req = new Request('http://localhost:3001/api/auth/login', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        host: 'localhost:3001',
        origin: 'http://localhost:3001',
      },
      body: JSON.stringify({ email: 'user@shyaam.org', password: 'StrongPassword1!' }),
    });

    const res = await POST(req);
    expect(res.status).toBe(403);
    const json = await res.json();
    expect(json.error.code).toBe('ADMIN_REQUIRED');
    expect(res.headers.get('set-cookie')).toBeNull();
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(String(fetchMock.mock.calls[1][0])).toContain('/v1/auth/logout');
  });

  it('GET /api/admin/overview returns 401 when unauthenticated and refreshes expiring JWT transparently', async () => {
    const { GET } = await import('@/app/api/admin/overview/route');
    const unauthRes = await GET();
    expect(unauthRes.status).toBe(401);

    // Seed cookie with near-expiry JWT so BFF triggers /v1/auth/refresh before calling /v1/admin/overview
    const sealed = await sealAdminSession({
      accessToken: makeJwt(10),
      refreshToken: 'old-refresh-token-value-1234567890',
      user: ADMIN_USER,
      issuedAt: Date.now(),
      expiresAt: Date.now() + 60_000,
    });
    cookieJar.set(ADMIN_SESSION_COOKIE_NAME, sealed);

    const fetchMock = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            accessToken: makeJwt(900),
            refreshToken: 'rotated-refresh-token-value-123456',
            user: ADMIN_USER,
          }),
          { status: 200 }
        )
      )
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            metrics: {
              totalUsers: 42,
              suspendedUsers: 1,
              totalRequests: 19,
              pendingVerificationRequests: 4,
              pendingReports: 2,
              mutuallyConfirmedAssistance: 8,
              activeUrgencyBoosts: 0,
            },
          }),
          { status: 200 }
        )
      );

    const authedRes = await GET();
    expect(authedRes.status).toBe(200);
    const body = await authedRes.json();
    expect(body.metrics.totalUsers).toBe(42);
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(String(fetchMock.mock.calls[0][0])).toContain('/v1/auth/refresh');
    expect(String(fetchMock.mock.calls[1][0])).toContain('/v1/admin/overview');
    expect(authedRes.headers.get('set-cookie')).toContain(ADMIN_SESSION_COOKIE_NAME);
  });

  it('POST /api/admin/requests/[id]/moderate validates UUID and forwards decision', async () => {
    const sealed = await sealAdminSession({
      accessToken: makeJwt(900),
      refreshToken: 'valid-refresh-token-1234567890',
      user: ADMIN_USER,
      issuedAt: Date.now(),
      expiresAt: Date.now() + 60_000,
    });
    cookieJar.set(ADMIN_SESSION_COOKIE_NAME, sealed);

    const { POST } = await import('@/app/api/admin/requests/[id]/moderate/route');
    const badRes = await POST(
      new Request('http://localhost:3001/api/admin/requests/not-a-uuid/moderate', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          host: 'localhost:3001',
          origin: 'http://localhost:3001',
        },
        body: JSON.stringify({ decision: 'APPROVED' }),
      }),
      { params: Promise.resolve({ id: 'not-a-uuid' }) }
    );
    expect(badRes.status).toBe(400);

    const fetchMock = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          success: true,
          moderationStatus: 'APPROVED',
          verificationStatus: 'VERIFIED',
          assistanceStatus: 'AVAILABLE',
        }),
        { status: 200 }
      )
    );

    const validId = '22222222-2222-4222-8222-222222222222';
    const okRes = await POST(
      new Request(`http://localhost:3001/api/admin/requests/${validId}/moderate`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          host: 'localhost:3001',
          origin: 'http://localhost:3001',
        },
        body: JSON.stringify({ decision: 'APPROVED', note: 'Verified institutional bill.' }),
      }),
      { params: Promise.resolve({ id: validId }) }
    );
    expect(okRes.status).toBe(200);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(String(fetchMock.mock.calls[0][0])).toContain(
      `/v1/admin/requests/${validId}/moderate`
    );
  });

  it('POST /api/admin/reports/[id]/status blocks cross-origin CSRF requests', async () => {
    const { POST } = await import('@/app/api/admin/reports/[id]/status/route');
    const validId = '33333333-3333-4333-8333-333333333333';
    const res = await POST(
      new Request(`http://localhost:3001/api/admin/reports/${validId}/status`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          host: 'localhost:3001',
          origin: 'https://attacker.example',
        },
        body: JSON.stringify({ status: 'RESOLVED' }),
      }),
      { params: Promise.resolve({ id: validId }) }
    );
    expect(res.status).toBe(403);
  });

  it('deduplicates concurrent refresh-token rotations across parallel BFF calls', async () => {
    const sealed = await sealAdminSession({
      accessToken: makeJwt(10),
      refreshToken: 'parallel-refresh-token-value-123456',
      user: ADMIN_USER,
      issuedAt: Date.now(),
      expiresAt: Date.now() + 60_000,
    });
    cookieJar.set(ADMIN_SESSION_COOKIE_NAME, sealed);

    let refreshCount = 0;
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url.includes('/v1/auth/refresh')) {
        refreshCount += 1;
        await new Promise((r) => setTimeout(r, 15));
        return new Response(
          JSON.stringify({
            accessToken: makeJwt(900),
            refreshToken: 'rotated-parallel-token-789012',
            user: ADMIN_USER,
          }),
          { status: 200 }
        );
      }
      return new Response(
        JSON.stringify({
          metrics: {
            totalUsers: 10,
            suspendedUsers: 0,
            totalRequests: 5,
            pendingVerificationRequests: 2,
            pendingReports: 1,
            mutuallyConfirmedAssistance: 3,
            activeUrgencyBoosts: 0,
          },
        }),
        { status: 200 }
      );
    });

    const { GET: getOverview } = await import('@/app/api/admin/overview/route');
    const [res1, res2] = await Promise.all([getOverview(), getOverview()]);

    expect(res1.status).toBe(200);
    expect(res2.status).toBe(200);
    expect(refreshCount).toBe(1);
  });
});
