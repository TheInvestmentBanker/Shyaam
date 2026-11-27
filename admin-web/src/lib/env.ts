const DEV_BACKEND_URL = 'http://127.0.0.1:4000';
const DEV_SESSION_SECRET = 'dev-only-admin-session-secret-not-for-production-use-32';

export interface ServerEnvConfig {
  backendApiUrl: string;
  sessionSecret: string;
  backendTimeoutMs: number;
  isProd: boolean;
}

function isPlaceholderSecret(value: string): boolean {
  const lower = value.toLowerCase();
  return (
    !value ||
    lower.includes('change_me') ||
    lower.includes('dev-only') ||
    lower.includes('example')
  );
}

export function buildServerEnvConfig(
  rawEnv: Record<string, string | undefined> = process.env
): ServerEnvConfig {
  const isProd = (rawEnv.NODE_ENV || 'development').trim() === 'production';

  const rawBackendUrl = (rawEnv.BACKEND_API_URL || '').trim();
  const backendApiUrl = (rawBackendUrl || (isProd ? '' : DEV_BACKEND_URL)).replace(/\/+$/, '');

  if (!backendApiUrl) {
    throw new Error(
      'BACKEND_API_URL is required in production (e.g. https://api.your-domain.com).'
    );
  }

  let parsedUrl: URL;
  try {
    parsedUrl = new URL(backendApiUrl);
  } catch {
    throw new Error(`Invalid BACKEND_API_URL: "${backendApiUrl}". Expected valid http(s) URL.`);
  }
  if (parsedUrl.protocol !== 'http:' && parsedUrl.protocol !== 'https:') {
    throw new Error('BACKEND_API_URL must use http:// or https://.');
  }

  const rawSecret = (rawEnv.ADMIN_SESSION_SECRET || '').trim();
  let sessionSecret: string;

  if (isProd) {
    if (!rawSecret || isPlaceholderSecret(rawSecret) || rawSecret.length < 32) {
      throw new Error(
        'ADMIN_SESSION_SECRET must be at least 32 characters and cannot use a placeholder or dev fallback in production.'
      );
    }
    if (new Set(rawSecret).size < 8) {
      throw new Error('ADMIN_SESSION_SECRET does not have sufficient character entropy.');
    }
    sessionSecret = rawSecret;
  } else {
    sessionSecret = rawSecret || DEV_SESSION_SECRET;
  }

  const rawTimeout = rawEnv.BACKEND_TIMEOUT_MS?.trim();
  const parsedTimeout = rawTimeout ? Number(rawTimeout) : 30000;
  const backendTimeoutMs =
    Number.isFinite(parsedTimeout) && parsedTimeout >= 1000 && parsedTimeout <= 60000
      ? Math.floor(parsedTimeout)
      : 30000;

  return {
    backendApiUrl,
    sessionSecret,
    backendTimeoutMs,
    isProd,
  };
}

export function getServerEnv(): ServerEnvConfig {
  return buildServerEnvConfig(process.env);
}
