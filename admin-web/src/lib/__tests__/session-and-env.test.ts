import { describe, expect, it } from 'vitest';
import { buildServerEnvConfig } from '@/lib/env';
import {
  isAdminAccount,
  isJwtExpiringSoon,
  sealAdminSession,
  unsealAdminSession,
} from '@/lib/session';
import { verifySameOriginRequest } from '@/lib/csrf';
import { formatBytes, formatEventLabel, formatInr } from '@/lib/formatters';
import type { AdminUser } from '@/types/admin';

const STRONG_SECRET = '9f8e7d6c5b4a39281706f5e4d3c2b1a09f8e7d6c5b4a39281706f5e4d3c2b1a0';

const SAMPLE_ADMIN: AdminUser = {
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
  createdAt: Date.now(),
};

function makeFakeJwt(expSecondsFromNow: number): string {
  const header = Buffer.from(JSON.stringify({ alg: 'HS256', typ: 'JWT' })).toString('base64url');
  const payload = Buffer.from(
    JSON.stringify({
      sub: SAMPLE_ADMIN.id,
      isAdmin: true,
      exp: Math.floor(Date.now() / 1000) + expSecondsFromNow,
    })
  ).toString('base64url');
  return `${header}.${payload}.signature`;
}

describe('Server Environment Validation', () => {
  it('fails closed in production when BACKEND_API_URL or ADMIN_SESSION_SECRET are missing or weak', () => {
    expect(() => buildServerEnvConfig({ NODE_ENV: 'production' })).toThrow(
      /BACKEND_API_URL/
    );

    expect(() =>
      buildServerEnvConfig({
        NODE_ENV: 'production',
        BACKEND_API_URL: 'https://api.shyaam.org',
        ADMIN_SESSION_SECRET: 'short',
      })
    ).toThrow(/ADMIN_SESSION_SECRET/);

    expect(() =>
      buildServerEnvConfig({
        NODE_ENV: 'production',
        BACKEND_API_URL: 'https://api.shyaam.org',
        ADMIN_SESSION_SECRET: 'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',
      })
    ).toThrow(/entropy/);
  });

  it('validates clean production config and strips trailing slashes', () => {
    const cfg = buildServerEnvConfig({
      NODE_ENV: 'production',
      BACKEND_API_URL: 'https://api.shyaam.org/',
      ADMIN_SESSION_SECRET: STRONG_SECRET,
      BACKEND_TIMEOUT_MS: '20000',
    });

    expect(cfg.isProd).toBe(true);
    expect(cfg.backendApiUrl).toBe('https://api.shyaam.org');
    expect(cfg.backendTimeoutMs).toBe(20000);
  });
});

describe('AES-256-GCM Sealed Admin Session', () => {
  it('seals and unseals a valid admin session', async () => {
    const sealed = await sealAdminSession(
      {
        accessToken: makeFakeJwt(900),
        refreshToken: 'refresh-opaque-token-1234567890',
        user: SAMPLE_ADMIN,
        issuedAt: Date.now(),
        expiresAt: Date.now() + 60_000,
      },
      STRONG_SECRET
    );

    expect(sealed.startsWith('v1.')).toBe(true);
    const unsealed = await unsealAdminSession(sealed, STRONG_SECRET);
    expect(unsealed).not.toBeNull();
    expect(unsealed?.user.email).toBe('admin@shyaam.org');
    expect(unsealed?.accessToken).toContain('.');
  });

  it('rejects tampered tokens, wrong secrets, expired sessions, and non-admins', async () => {
    const sealed = await sealAdminSession(
      {
        accessToken: makeFakeJwt(900),
        refreshToken: 'refresh-opaque-token-1234567890',
        user: SAMPLE_ADMIN,
        issuedAt: Date.now(),
        expiresAt: Date.now() + 60_000,
      },
      STRONG_SECRET
    );

    const parts = sealed.split('.');
    const tampered = `${parts[0]}.${parts[1]}.${parts[2].slice(0, -2)}xx`;

    expect(await unsealAdminSession(tampered, STRONG_SECRET)).toBeNull();
    expect(await unsealAdminSession(sealed, 'different-secret-0123456789abcdef0123456789')).toBeNull();

    const expired = await sealAdminSession(
      {
        accessToken: makeFakeJwt(900),
        refreshToken: 'refresh-opaque-token-1234567890',
        user: SAMPLE_ADMIN,
        issuedAt: Date.now() - 120_000,
        expiresAt: Date.now() - 1_000,
      },
      STRONG_SECRET
    );
    expect(await unsealAdminSession(expired, STRONG_SECRET)).toBeNull();

    const nonAdmin = await sealAdminSession(
      {
        accessToken: makeFakeJwt(900),
        refreshToken: 'refresh-opaque-token-1234567890',
        user: { ...SAMPLE_ADMIN, isAdmin: false, roles: ['DONOR', 'BENEFICIARY'] },
        issuedAt: Date.now(),
        expiresAt: Date.now() + 60_000,
      },
      STRONG_SECRET
    );
    expect(await unsealAdminSession(nonAdmin, STRONG_SECRET)).toBeNull();
    expect(isAdminAccount({ ...SAMPLE_ADMIN, accountStatus: 'SUSPENDED' })).toBe(false);
  });

  it('detects JWTs expiring soon', () => {
    expect(isJwtExpiringSoon(makeFakeJwt(900), 60)).toBe(false);
    expect(isJwtExpiringSoon(makeFakeJwt(30), 60)).toBe(true);
    expect(isJwtExpiringSoon('malformed-jwt', 60)).toBe(true);
  });
});

describe('CSRF Origin Verification & Formatters', () => {
  it('allows GET and same-origin POST, blocks cross-site requests', () => {
    const getReq = new Request('http://localhost:3001/api/admin/overview', { method: 'GET' });
    expect(verifySameOriginRequest(getReq)).toBeNull();

    const sameOriginPost = new Request('http://localhost:3001/api/auth/login', {
      method: 'POST',
      headers: {
        host: 'localhost:3001',
        origin: 'http://localhost:3001',
        'sec-fetch-site': 'same-origin',
      },
    });
    expect(verifySameOriginRequest(sameOriginPost)).toBeNull();

    const crossOriginPost = new Request('http://localhost:3001/api/auth/login', {
      method: 'POST',
      headers: {
        host: 'localhost:3001',
        origin: 'https://evil.example',
      },
    });
    expect(verifySameOriginRequest(crossOriginPost)?.status).toBe(403);

    const crossSiteHeaderPost = new Request('http://localhost:3001/api/auth/login', {
      method: 'POST',
      headers: {
        host: 'localhost:3001',
        'sec-fetch-site': 'cross-site',
      },
    });
    expect(verifySameOriginRequest(crossSiteHeaderPost)?.status).toBe(403);
  });

  it('formats INR currency, bytes, and audit event labels', () => {
    expect(formatInr(12500)).toContain('12,500');
    expect(formatBytes(2048)).toBe('2 KB');
    expect(formatEventLabel('ADMIN_MODERATION_APPROVED')).toBe('Admin Moderation Approved');
  });
});
