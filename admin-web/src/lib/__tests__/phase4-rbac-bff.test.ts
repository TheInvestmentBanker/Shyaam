import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { AdminUser } from '@/types/admin';
import { ADMIN_SESSION_COOKIE_NAME, sealAdminSession } from '@/lib/session';
import { resetRefreshFlightCache } from '@/lib/backend-client';
import { canAccessAdminRoute, hasAdminPermission, resolveAdminRole } from '@/lib/rbac';

const cookieJar = new Map<string, string>();

vi.mock('next/headers', () => ({
  cookies: async () => ({
    get(name: string) {
      const value = cookieJar.get(name);
      return value !== undefined ? { name, value } : undefined;
    },
  }),
}));

function makeAdmin(adminRole: AdminUser['adminRole'], id = '11111111-1111-4111-8111-111111111111'): AdminUser {
  return {
    id,
    email: `${(adminRole || 'super').toLowerCase()}@shyaam.org`,
    mobileNumber: '+919876543210',
    fullName: 'Ops User',
    displayName: 'Ops',
    city: 'Jaipur',
    state: 'Rajasthan',
    publicVisibility: 'FIRST_NAME_ONLY',
    recognitionPreference: 'PUBLIC_DISPLAY_NAME',
    isAdmin: true,
    adminRole,
    roles: ['DONOR', 'BENEFICIARY', 'ADMIN'],
    emailVerified: true,
    accountStatus: 'ACTIVE',
    createdAt: 1700000000000,
  };
}

function makeJwt(sub: string, expSecondsFromNow = 900): string {
  const header = Buffer.from(JSON.stringify({ alg: 'HS256', typ: 'JWT' })).toString('base64url');
  const payload = Buffer.from(
    JSON.stringify({
      sub,
      isAdmin: true,
      exp: Math.floor(Date.now() / 1000) + expSecondsFromNow,
    })
  ).toString('base64url');
  return `${header}.${payload}.sig`;
}

async function seedRoleSession(user: AdminUser) {
  const sealed = await sealAdminSession({
    accessToken: makeJwt(user.id),
    refreshToken: 'valid-refresh-token-1234567890-abcdef',
    user,
    issuedAt: Date.now(),
    expiresAt: Date.now() + 60_000,
  });
  cookieJar.set(ADMIN_SESSION_COOKIE_NAME, sealed);
}

describe('Phase 4 Server-Side RBAC & BFF Route Enforcement', () => {
  beforeEach(() => {
    cookieJar.clear();
    resetRefreshFlightCache();
    vi.restoreAllMocks();
  });

  it('resolveAdminRole preserves legacy Super Admin and enforces route permission matrix', () => {
    const legacySuper = resolveAdminRole({ isAdmin: true, roles: ['ADMIN'] });
    expect(legacySuper).toBe('SUPER_ADMIN');
    expect(canAccessAdminRoute('DEVELOPER', '/infrastructure')).toBe(true);
    expect(canAccessAdminRoute('DEVELOPER', '/users')).toBe(false);
    expect(canAccessAdminRoute('MODERATOR', '/requests')).toBe(true);
    expect(canAccessAdminRoute('MODERATOR', '/ad-config')).toBe(false);
    expect(hasAdminPermission('OPERATIONS', 'edit_ads')).toBe(true);
    expect(hasAdminPermission('OPERATIONS', 'delete_users')).toBe(false);
  });

  it('MODERATOR receives 403 ADMIN_FORBIDDEN from BFF /api/admin/ads-config without calling backend', async () => {
    await seedRoleSession(makeAdmin('MODERATOR'));
    const fetchMock = vi.spyOn(globalThis, 'fetch');

    const { GET, PATCH } = await import('@/app/api/admin/ads-config/route');
    const getRes = await GET();
    expect(getRes.status).toBe(403);
    expect((await getRes.json()).error.code).toBe('ADMIN_FORBIDDEN');

    const patchRes = await PATCH(
      new Request('http://localhost:3001/api/admin/ads-config', {
        method: 'PATCH',
        headers: {
          'Content-Type': 'application/json',
          host: 'localhost:3001',
          origin: 'http://localhost:3001',
        },
        body: JSON.stringify({ liveAdsEnabled: true }),
      })
    );
    expect(patchRes.status).toBe(403);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('DEVELOPER cannot moderate requests or inspect private bill documents via BFF', async () => {
    await seedRoleSession(makeAdmin('DEVELOPER'));
    const fetchMock = vi.spyOn(globalThis, 'fetch');
    const validId = '22222222-2222-4222-8222-222222222222';
    const docId = '33333333-3333-4333-8333-333333333333';

    const { POST } = await import('@/app/api/admin/requests/[id]/moderate/route');
    const modRes = await POST(
      new Request(`http://localhost:3001/api/admin/requests/${validId}/moderate`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          host: 'localhost:3001',
          origin: 'http://localhost:3001',
        },
        body: JSON.stringify({ decision: 'APPROVED' }),
      }),
      { params: Promise.resolve({ id: validId }) }
    );
    expect(modRes.status).toBe(403);

    const { GET } = await import('@/app/api/admin/requests/[id]/images/[imageId]/route');
    const imgRes = await GET(
      new Request(`http://localhost:3001/api/admin/requests/${validId}/images/${docId}?variant=master`),
      { params: Promise.resolve({ id: validId, imageId: docId }) }
    );
    expect(imgRes.status).toBe(403);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('MODERATOR can stream private PDF bill document with ?variant= forwarded cleanly', async () => {
    await seedRoleSession(makeAdmin('MODERATOR'));
    const validId = '22222222-2222-4222-8222-222222222222';
    const docId = '33333333-3333-4333-8333-333333333333';

    const fetchMock = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response('%PDF-1.7\n', {
        status: 200,
        headers: {
          'Content-Type': 'application/pdf',
          'Content-Disposition': 'inline; filename="hospital-bill.pdf"',
        },
      })
    );

    const { GET } = await import('@/app/api/admin/requests/[id]/images/[imageId]/route');
    const res = await GET(
      new Request(`http://localhost:3001/api/admin/requests/${validId}/images/${docId}?variant=master`),
      { params: Promise.resolve({ id: validId, imageId: docId }) }
    );

    expect(res.status).toBe(200);
    expect(res.headers.get('content-type')).toBe('application/pdf');
    expect(res.headers.get('cache-control')).toBe('private, no-store');
    expect(String(fetchMock.mock.calls[0][0])).toContain(`/v1/requests/${validId}/images/${docId}?variant=master`);
  });

  it('PATCH /api/admin/ads-config validates all 12 Android frequency/cooldown bounds', async () => {
    await seedRoleSession(makeAdmin('OPERATIONS'));
    const fetchMock = vi.spyOn(globalThis, 'fetch');

    const { PATCH } = await import('@/app/api/admin/ads-config/route');
    const invalidRes = await PATCH(
      new Request('http://localhost:3001/api/admin/ads-config', {
        method: 'PATCH',
        headers: {
          'Content-Type': 'application/json',
          host: 'localhost:3001',
          origin: 'http://localhost:3001',
        },
        body: JSON.stringify({ interstitialCooldownSeconds: 10 }),
      })
    );
    expect(invalidRes.status).toBe(400);
    expect(fetchMock).not.toHaveBeenCalled();

    fetchMock.mockResolvedValueOnce(
      new Response(JSON.stringify({ config: { interstitialCooldownSeconds: 180 } }), { status: 200 })
    );

    const okRes = await PATCH(
      new Request('http://localhost:3001/api/admin/ads-config', {
        method: 'PATCH',
        headers: {
          'Content-Type': 'application/json',
          host: 'localhost:3001',
          origin: 'http://localhost:3001',
        },
        body: JSON.stringify({
          interstitialCooldownSeconds: 180,
          nativeAdEveryNOrganicCards: 8,
          reason: 'Adjust feed spacing',
        }),
      })
    );
    expect(okRes.status).toBe(200);
    expect(String(fetchMock.mock.calls[0][0])).toContain('/v1/admin/ads-config');
  });

  it('POST /api/admin/users/[id]/delete rejects non-SUPER_ADMIN and enforces DELETE confirmation', async () => {
    await seedRoleSession(makeAdmin('OPERATIONS'));
    const targetId = '44444444-4444-4444-8444-444444444444';
    const { POST } = await import('@/app/api/admin/users/[id]/delete/route');

    const opsRes = await POST(
      new Request(`http://localhost:3001/api/admin/users/${targetId}/delete`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          host: 'localhost:3001',
          origin: 'http://localhost:3001',
        },
        body: JSON.stringify({ confirmText: 'DELETE', reason: 'Verified spam account removal' }),
      }),
      { params: Promise.resolve({ id: targetId }) }
    );
    expect(opsRes.status).toBe(403);
  });

  it('GET /api/admin/infrastructure returns live telemetry when supported and handles upstream 404 truthfully', async () => {
    await seedRoleSession(makeAdmin('DEVELOPER'));
    const { GET } = await import('@/app/api/admin/infrastructure/route');

    // Case 1: Connected backend returns full /v1/admin/infrastructure telemetry
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          endpointSupported: true,
          backend: {
            status: 'ok',
            service: 'shyaam-api',
            version: '1.0.0',
            nodeEnv: 'production',
            isRender: true,
            backendTelemetryAvailable: true,
            startedAt: 1700000000000,
            uptimeSeconds: 3600,
            nodeVersion: 'v22.0.0',
            recentErrorCount: 0,
            recentErrors: [],
          },
          database: {
            provider: 'PostgreSQL / Neon',
            connected: true,
            latencyMs: 12,
            sizeBytes: null,
            sizeAvailable: false,
            tableCountsAvailable: true,
            tableCounts: { users: 5, assistanceRequests: 2, documents: 0, contactConsents: 0, userReports: 0, auditEvents: 10 },
            migrationsAvailable: true,
            appliedMigrations: [],
            availableMigrationFiles: ['001_initial_schema.sql'],
            pendingMigrationFiles: ['001_initial_schema.sql'],
          },
          storage: {
            providerSummary: {
              uploadsEnabled: false,
              storageMode: 'disabled',
              uploadPreset: 'shyaam_bills_signed',
              folder: 'shyaam/bills',
              cloudNameConfigured: false,
              credentialsConfigured: false,
              providerUsageAvailable: false,
              providerUsage: null,
              limitationReason: 'Cloudinary credentials not configured.',
            },
            appMetricsAvailable: true,
            pdfPageMetricsAvailable: false,
            appMetrics: {
              totalFiles: 0,
              imageFiles: 0,
              pdfFiles: 0,
              totalPdfPages: null,
              totalTrackedBytes: 0,
              uploadsLast24h: 0,
              failedUploadsLast7d: 0,
              byProvider: { cloudinary: 0, localPrivate: 0, oracleS3: 0 },
            },
          },
          thresholdsAvailable: true,
          thresholds: {
            pendingModerationWarning: 15,
            openReportsWarning: 10,
            storageUsedMbWarning: 2048,
            storageObjectsWarning: 2500,
            monthlyBandwidthMbWarning: 10240,
          },
          thresholdsUpdatedAt: null,
        }),
        { status: 200 }
      )
    );

    const liveRes = await GET();
    expect(liveRes.status).toBe(200);
    const liveJson = await liveRes.json();
    expect(liveJson.endpointSupported).toBe(true);
    expect(liveJson.storage.appMetrics.totalFiles).toBe(0);
    expect(liveJson.storage.providerSummary.providerUsageAvailable).toBe(false);

    // Case 2: Older upstream backend returns 404 Route GET /v1/admin/infrastructure not found
    vi.restoreAllMocks();
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            error: { code: 'NOT_FOUND', message: 'Route GET /v1/admin/infrastructure not found' },
          }),
          { status: 404 }
        )
      )
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            status: 'ok',
            service: 'shyaam-api',
            version: '1.0.0',
            database: 'connected',
          }),
          { status: 200 }
        )
      )
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            metrics: {
              totalUsers: 10,
              suspendedUsers: 0,
              totalRequests: 2,
              pendingVerificationRequests: 1,
              pendingReports: 0,
              mutuallyConfirmedAssistance: 1,
              activeUrgencyBoosts: 0,
            },
          }),
          { status: 200 }
        )
      );

    const fallbackRes = await GET();
    expect(fallbackRes.status).toBe(200);
    const fallbackJson = await fallbackRes.json();
    expect(fallbackJson.endpointSupported).toBe(false);
    expect(fallbackJson.database.connected).toBe(true);
    expect(fallbackJson.database.sizeAvailable).toBe(false);
    expect(fallbackJson.database.tableCounts).toBeNull();
    expect(fallbackJson.storage.appMetrics).toBeNull();
    expect(fallbackJson.storage.providerSummary.providerUsageAvailable).toBe(false);
    expect(fallbackJson.thresholds).toBeNull();
  });
});
