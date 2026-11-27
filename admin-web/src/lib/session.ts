import type { AdminUser } from '@/types/admin';
import { getServerEnv } from '@/lib/env';

export const ADMIN_SESSION_COOKIE_NAME = 'shyaam_admin_session';
export const ADMIN_SESSION_TTL_SECONDS = 60 * 60 * 24 * 7; // 7 days

export interface AdminSessionPayload {
  accessToken: string;
  refreshToken: string;
  user: AdminUser;
  issuedAt: number;
  expiresAt: number;
}

const textEncoder = new TextEncoder();
const textDecoder = new TextDecoder();

function toBase64Url(bytes: Uint8Array): string {
  if (typeof Buffer !== 'undefined') {
    return Buffer.from(bytes)
      .toString('base64')
      .replace(/\+/g, '-')
      .replace(/\//g, '_')
      .replace(/=+$/g, '');
  }
  let binary = '';
  for (let i = 0; i < bytes.length; i += 1) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '');
}

function fromBase64Url(value: string): Uint8Array {
  const padded = value.replace(/-/g, '+').replace(/_/g, '/');
  const padLen = (4 - (padded.length % 4)) % 4;
  const base64 = padded + '='.repeat(padLen);
  if (typeof Buffer !== 'undefined') {
    return new Uint8Array(Buffer.from(base64, 'base64'));
  }
  const binary = atob(base64);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i += 1) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

async function deriveAesKey(secret: string): Promise<CryptoKey> {
  const keyMaterial = await crypto.subtle.digest(
    'SHA-256',
    textEncoder.encode(`shyaam-admin-bff-v1:${secret}`)
  );
  return crypto.subtle.importKey('raw', keyMaterial, { name: 'AES-GCM' }, false, [
    'encrypt',
    'decrypt',
  ]);
}

export function isAdminAccount(user: Partial<AdminUser> | null | undefined): user is AdminUser {
  if (!user) return false;
  const hasAdminFlag = Boolean(user.isAdmin) || Boolean(user.roles?.includes('ADMIN'));
  return hasAdminFlag && user.accountStatus === 'ACTIVE';
}

export async function sealAdminSession(
  payload: AdminSessionPayload,
  secretOverride?: string
): Promise<string> {
  const secret = secretOverride ?? getServerEnv().sessionSecret;
  const key = await deriveAesKey(secret);
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const plaintext = textEncoder.encode(JSON.stringify(payload));
  const ciphertext = new Uint8Array(
    await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, key, plaintext)
  );
  return `v1.${toBase64Url(iv)}.${toBase64Url(ciphertext)}`;
}

export async function unsealAdminSession(
  token: string | undefined | null,
  secretOverride?: string
): Promise<AdminSessionPayload | null> {
  if (!token || typeof token !== 'string') return null;
  const parts = token.split('.');
  if (parts.length !== 3 || parts[0] !== 'v1') return null;

  try {
    const secret = secretOverride ?? getServerEnv().sessionSecret;
    const key = await deriveAesKey(secret);
    const iv = fromBase64Url(parts[1]);
    const ciphertext = fromBase64Url(parts[2]);
    if (iv.length !== 12 || ciphertext.length < 16) return null;

    const decrypted = await crypto.subtle.decrypt(
      { name: 'AES-GCM', iv: new Uint8Array(iv) },
      key,
      new Uint8Array(ciphertext)
    );
    const parsed = JSON.parse(textDecoder.decode(decrypted)) as AdminSessionPayload;
    if (
      !parsed ||
      typeof parsed.accessToken !== 'string' ||
      typeof parsed.refreshToken !== 'string' ||
      typeof parsed.expiresAt !== 'number' ||
      !isAdminAccount(parsed.user)
    ) {
      return null;
    }
    if (parsed.expiresAt <= Date.now()) {
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

export function isJwtExpiringSoon(jwtToken: string, bufferSeconds = 60): boolean {
  try {
    const parts = jwtToken.split('.');
    if (parts.length !== 3) return true;
    const payloadBytes = fromBase64Url(parts[1]);
    const payload = JSON.parse(textDecoder.decode(payloadBytes)) as { exp?: number };
    if (typeof payload.exp !== 'number') return true;
    return payload.exp * 1000 <= Date.now() + bufferSeconds * 1000;
  } catch {
    return true;
  }
}

export function buildSessionCookieOptions(isProd: boolean, maxAgeSeconds = ADMIN_SESSION_TTL_SECONDS) {
  return {
    name: ADMIN_SESSION_COOKIE_NAME,
    httpOnly: true,
    sameSite: 'lax' as const,
    path: '/',
    secure: isProd,
    maxAge: maxAgeSeconds,
  };
}
