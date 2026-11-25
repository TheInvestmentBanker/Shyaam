import crypto from 'node:crypto';
import { env } from '../config/env.js';

let cachedKeys = null;
let cachedKeysFetchedAt = 0;
const KEYS_CACHE_TTL_MS = 12 * 60 * 60 * 1000; // 12 hours (Google recommends <= 24h)

export async function fetchGoogleSsvVerifierKeys(keysUrl = env.admob.ssvKeysUrl) {
  const now = Date.now();
  if (cachedKeys && now - cachedKeysFetchedAt < KEYS_CACHE_TTL_MS) {
    return cachedKeys;
  }
  const response = await fetch(keysUrl, { method: 'GET' });
  if (!response.ok) {
    throw new Error(`Failed to fetch AdMob SSV verifier keys: HTTP ${response.status}`);
  }
  const json = await response.json();
  if (!Array.isArray(json.keys)) {
    throw new Error('Invalid AdMob SSV verifier keys payload');
  }
  const map = new Map();
  for (const entry of json.keys) {
    if (entry.keyId && entry.pem) {
      map.set(String(entry.keyId), entry.pem);
    }
  }
  cachedKeys = map;
  cachedKeysFetchedAt = now;
  return map;
}

const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const GOOGLE_TEST_REWARDED_UNIT_SUFFIX = '5224354917';

export function isValidUuid(value) {
  return typeof value === 'string' && UUID_REGEX.test(value.trim());
}

/**
 * Verifies Google AdMob Rewarded SSV query string using ECDSA-SHA256.
 * Per Google AdMob SSV documentation, Google signs the URL-decoded UTF-8 query string
 * before `&signature=...` (also supporting an exact raw fallback when no percent-encoding is present).
 */
export function verifySsvSignatureWithPem(rawQueryString, signatureBase64Url, publicKeyPem) {
  if (!rawQueryString || !signatureBase64Url || !publicKeyPem) return false;
  const sigIndex = rawQueryString.indexOf('&signature=');
  if (sigIndex <= 0) return false;

  const rawPrefix = rawQueryString.slice(0, sigIndex);
  const candidates = [];
  try {
    const decodedPrefix = decodeURIComponent(rawPrefix);
    candidates.push(decodedPrefix);
  } catch {
    // Malformed percent encoding; only try rawPrefix below
  }
  if (!candidates.includes(rawPrefix)) {
    candidates.push(rawPrefix);
  }

  const signatureBuffer = Buffer.from(signatureBase64Url, 'base64url');
  for (const candidate of candidates) {
    const verifier = crypto.createVerify('SHA256');
    verifier.update(candidate, 'utf8');
    verifier.end();
    if (verifier.verify(publicKeyPem, signatureBuffer)) {
      return true;
    }
  }
  return false;
}

export function matchesConfiguredAdUnit(adUnitParam, configuredAdUnitId, allowGoogleTestUnit = false) {
  const received = String(adUnitParam || '').trim();
  const configured = String(configuredAdUnitId || '').trim();
  if (!received || !configured) return false;

  const configuredSuffix = configured.includes('/') ? configured.split('/').pop() : configured;
  if (received === configured || received === configuredSuffix) {
    return true;
  }
  if (
    allowGoogleTestUnit &&
    (received === `ca-app-pub-3940256099942544/${GOOGLE_TEST_REWARDED_UNIT_SUFFIX}` ||
      received === GOOGLE_TEST_REWARDED_UNIT_SUFFIX)
  ) {
    return true;
  }
  return false;
}

export async function verifyAdmobSsvCallback(rawQueryString, queryParams) {
  const { signature, key_id: keyId } = queryParams;
  if (env.admob.skipSignatureInTest) {
    return { valid: true, keyId: String(keyId || 'test-key') };
  }
  if (!signature || !keyId) {
    return { valid: false, reason: 'MISSING_SIGNATURE_OR_KEY_ID' };
  }
  const keys = await fetchGoogleSsvVerifierKeys();
  const pem = keys.get(String(keyId));
  if (!pem) {
    return { valid: false, reason: 'UNKNOWN_KEY_ID' };
  }
  const valid = verifySsvSignatureWithPem(rawQueryString, signature, pem);
  return { valid, keyId: String(keyId), reason: valid ? 'OK' : 'INVALID_SIGNATURE' };
}

export function parseSsvCustomData(customDataRaw) {
  if (!customDataRaw) return null;
  const trimmed = String(customDataRaw).trim();
  if (isValidUuid(trimmed)) {
    return { requestId: trimmed };
  }
  try {
    const parsed = JSON.parse(trimmed);
    if (typeof parsed === 'object' && parsed !== null && isValidUuid(parsed.requestId)) {
      return { requestId: parsed.requestId.trim() };
    }
  } catch {
    return null;
  }
  return null;
}
