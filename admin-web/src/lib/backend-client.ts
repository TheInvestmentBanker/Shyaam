import { cookies } from 'next/headers';
import { NextResponse } from 'next/server';
import { getServerEnv } from '@/lib/env';
import {
  ADMIN_SESSION_COOKIE_NAME,
  ADMIN_SESSION_TTL_SECONDS,
  type AdminSessionPayload,
  buildSessionCookieOptions,
  isAdminAccount,
  isJwtExpiringSoon,
  sealAdminSession,
  unsealAdminSession,
} from '@/lib/session';
import {
  hasAdminPermission,
  resolveAdminRole,
  type AdminPermission,
} from '@/lib/rbac';
import type { AdminUser, ApiErrorResponse } from '@/types/admin';

export interface BackendAuthResponse {
  accessToken: string;
  refreshToken: string;
  user: AdminUser;
}

export interface BffJsonResult<T> {
  ok: boolean;
  status: number;
  data?: T;
  error?: ApiErrorResponse['error'];
  updatedSessionCookie?: string | null;
  clearSessionCookie?: boolean;
}

function normalizeBackendError(
  status: number,
  body: unknown,
  fallbackMessage: string
): ApiErrorResponse['error'] {
  if (
    body &&
    typeof body === 'object' &&
    'error' in body &&
    body.error &&
    typeof body.error === 'object'
  ) {
    const errObj = body.error as Record<string, unknown>;
    return {
      code: typeof errObj.code === 'string' ? errObj.code : `HTTP_${status}`,
      message: typeof errObj.message === 'string' ? errObj.message : fallbackMessage,
      ...(Array.isArray(errObj.details) ? { details: errObj.details } : {}),
    };
  }
  return {
    code: status === 401 ? 'AUTH_REQUIRED' : `HTTP_${status}`,
    message: fallbackMessage,
  };
}

async function fetchBackendRaw(
  path: string,
  init: RequestInit & { timeoutMs?: number } = {}
): Promise<Response> {
  const env = getServerEnv();
  const normalizedPath = path.startsWith('/') ? path : `/${path}`;
  const url = `${env.backendApiUrl}${normalizedPath}`;
  const timeoutMs = init.timeoutMs ?? env.backendTimeoutMs;

  return fetch(url, {
    ...init,
    cache: 'no-store',
    signal: AbortSignal.timeout(timeoutMs),
  });
}

async function parseJsonSafe(res: Response): Promise<unknown> {
  const text = await res.text();
  if (!text) return null;
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
}

export async function getCurrentAdminSession(): Promise<AdminSessionPayload | null> {
  const cookieStore = await cookies();
  const raw = cookieStore.get(ADMIN_SESSION_COOKIE_NAME)?.value;
  return unsealAdminSession(raw);
}

export function attachSessionCookie(
  response: NextResponse,
  sealedValue: string,
  isProd = getServerEnv().isProd
): NextResponse {
  response.cookies.set(sealedValue ? {
    ...buildSessionCookieOptions(isProd),
    value: sealedValue,
  } : {
    ...buildSessionCookieOptions(isProd, 0),
    value: '',
  });
  return response;
}

export function clearSessionCookie(
  response: NextResponse,
  isProd = getServerEnv().isProd
): NextResponse {
  response.cookies.set({
    ...buildSessionCookieOptions(isProd, 0),
    value: '',
  });
  return response;
}

export async function loginAdminWithBackend(
  email: string,
  password: string
): Promise<
  | { ok: true; user: AdminUser; sealedCookie: string }
  | { ok: false; status: number; error: ApiErrorResponse['error'] }
> {
  let res: Response;
  try {
    res = await fetchBackendRaw('/v1/auth/login', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Accept: 'application/json',
      },
      body: JSON.stringify({
        email,
        password,
        deviceInfo: 'Shyaam Admin Web BFF',
      }),
    });
  } catch (err) {
    const classified = classifyBackendFetchError(err);
    return {
      ok: false,
      status: classified.status,
      error: classified.error,
    };
  }

  const data = await parseJsonSafe(res);
  if (!res.ok) {
    return {
      ok: false,
      status: res.status,
      error: normalizeBackendError(res.status, data, 'Invalid administrator credentials.'),
    };
  }

  const authData = data as BackendAuthResponse | null;
  if (!authData?.accessToken || !authData?.refreshToken || !authData?.user) {
    return {
      ok: false,
      status: 502,
      error: {
        code: 'INVALID_BACKEND_RESPONSE',
        message: 'Backend returned an incomplete authentication payload.',
      },
    };
  }

  if (!isAdminAccount(authData.user)) {
    // Immediately revoke the issued refresh token on backend so non-admins never leave active sessions.
    try {
      await fetchBackendRaw('/v1/auth/logout', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ refreshToken: authData.refreshToken }),
      });
    } catch {
      // Best-effort cleanup
    }
    return {
      ok: false,
      status: 403,
      error: {
        code: 'ADMIN_REQUIRED',
        message:
          'This account does not have server-verified ADMIN privileges or is not active.',
      },
    };
  }

  const now = Date.now();
  const payload: AdminSessionPayload = {
    accessToken: authData.accessToken,
    refreshToken: authData.refreshToken,
    user: authData.user,
    issuedAt: now,
    expiresAt: now + ADMIN_SESSION_TTL_SECONDS * 1000,
  };

  const sealedCookie = await sealAdminSession(payload);
  return {
    ok: true,
    user: authData.user,
    sealedCookie,
  };
}

export type RefreshSessionResult =
  | { ok: true; session: AdminSessionPayload; sealedCookie: string }
  | { ok: false };

const REFRESH_GRACE_MS = 5000;
const inFlightRefreshes = new Map<string, Promise<RefreshSessionResult>>();
const recentRefreshes = new Map<string, { expiresAt: number; result: RefreshSessionResult }>();

export function resetRefreshFlightCache(): void {
  inFlightRefreshes.clear();
  recentRefreshes.clear();
}

function classifyBackendFetchError(err: unknown): {
  status: number;
  error: ApiErrorResponse['error'];
} {
  const isTimeout =
    err instanceof Error && (err.name === 'TimeoutError' || err.name === 'AbortError');
  if (isTimeout) {
    return {
      status: 504,
      error: {
        code: 'BACKEND_TIMEOUT',
        message:
          'The Shyaam API server timed out while waking up or processing this request. Please try again in a few seconds.',
      },
    };
  }
  return {
    status: 502,
    error: {
      code: 'BACKEND_UNREACHABLE',
      message: 'Unable to reach the Shyaam API server. Try again shortly.',
    },
  };
}

async function performRefreshRequest(
  currentSession: AdminSessionPayload
): Promise<RefreshSessionResult> {
  try {
    const res = await fetchBackendRaw('/v1/auth/refresh', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Accept: 'application/json',
      },
      body: JSON.stringify({
        refreshToken: currentSession.refreshToken,
        deviceInfo: 'Shyaam Admin Web BFF',
      }),
    });

    if (!res.ok) {
      return { ok: false };
    }

    const authData = (await parseJsonSafe(res)) as BackendAuthResponse | null;
    if (
      !authData?.accessToken ||
      !authData?.refreshToken ||
      !isAdminAccount(authData.user)
    ) {
      return { ok: false };
    }

    const now = Date.now();
    const updatedSession: AdminSessionPayload = {
      accessToken: authData.accessToken,
      refreshToken: authData.refreshToken,
      user: authData.user,
      issuedAt: now,
      expiresAt: now + ADMIN_SESSION_TTL_SECONDS * 1000,
    };
    const sealedCookie = await sealAdminSession(updatedSession);
    return { ok: true, session: updatedSession, sealedCookie };
  } catch {
    return { ok: false };
  }
}

export async function refreshAdminSession(
  currentSession: AdminSessionPayload
): Promise<RefreshSessionResult> {
  const key = currentSession.refreshToken;
  const now = Date.now();

  for (const [cachedKey, entry] of recentRefreshes.entries()) {
    if (entry.expiresAt <= now) {
      recentRefreshes.delete(cachedKey);
    }
  }

  const cached = recentRefreshes.get(key);
  if (cached && cached.expiresAt > now) {
    return cached.result;
  }

  const existingFlight = inFlightRefreshes.get(key);
  if (existingFlight) {
    return existingFlight;
  }

  const flight = performRefreshRequest(currentSession).finally(() => {
    inFlightRefreshes.delete(key);
  });
  inFlightRefreshes.set(key, flight);

  const result = await flight;
  if (result.ok) {
    recentRefreshes.set(key, {
      expiresAt: Date.now() + REFRESH_GRACE_MS,
      result,
    });
  }
  return result;
}

export async function logoutFromBackend(refreshToken: string | undefined): Promise<void> {
  if (!refreshToken) return;
  try {
    await fetchBackendRaw('/v1/auth/logout', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refreshToken }),
    });
  } catch {
    // Best-effort revocation; cookie will still be cleared locally.
  }
}

export async function callBackendAdminJson<T>(
  path: string,
  options: {
    method?: 'GET' | 'POST' | 'PATCH' | 'PUT' | 'DELETE';
    body?: unknown;
    requiredPermission?: AdminPermission;
  } = {}
): Promise<BffJsonResult<T>> {
  let session = await getCurrentAdminSession();
  if (!session) {
    return {
      ok: false,
      status: 401,
      error: {
        code: 'AUTH_REQUIRED',
        message: 'Your administrator session has expired. Please sign in again.',
      },
      clearSessionCookie: true,
    };
  }

  if (options.requiredPermission) {
    const role = resolveAdminRole(session.user);
    if (!hasAdminPermission(role, options.requiredPermission)) {
      return {
        ok: false,
        status: 403,
        error: {
          code: 'ADMIN_FORBIDDEN',
          message: `Your administrator role (${role || 'UNKNOWN'}) is not authorized for this action.`,
        },
      };
    }
  }

  let updatedSessionCookie: string | null = null;

  if (isJwtExpiringSoon(session.accessToken)) {
    const refreshed = await refreshAdminSession(session);
    if (!refreshed.ok) {
      return {
        ok: false,
        status: 401,
        error: {
          code: 'SESSION_EXPIRED',
          message: 'Your administrator session could not be renewed. Please sign in again.',
        },
        clearSessionCookie: true,
      };
    }
    session = refreshed.session;
    updatedSessionCookie = refreshed.sealedCookie;
  }

  const execute = (token: string) =>
    fetchBackendRaw(path, {
      method: options.method ?? 'GET',
      headers: {
        Authorization: `Bearer ${token}`,
        Accept: 'application/json',
        ...(options.body !== undefined ? { 'Content-Type': 'application/json' } : {}),
      },
      ...(options.body !== undefined ? { body: JSON.stringify(options.body) } : {}),
    });

  let res: Response;
  try {
    res = await execute(session.accessToken);
  } catch (err) {
    const classified = classifyBackendFetchError(err);
    return {
      ok: false,
      status: classified.status,
      error: classified.error,
      updatedSessionCookie,
    };
  }

  if (res.status === 401 && !updatedSessionCookie) {
    const refreshed = await refreshAdminSession(session);
    if (!refreshed.ok) {
      return {
        ok: false,
        status: 401,
        error: {
          code: 'SESSION_EXPIRED',
          message: 'Your administrator session has expired. Please sign in again.',
        },
        clearSessionCookie: true,
      };
    }
    session = refreshed.session;
    updatedSessionCookie = refreshed.sealedCookie;

    try {
      res = await execute(session.accessToken);
    } catch (err) {
      const classified = classifyBackendFetchError(err);
      return {
        ok: false,
        status: classified.status,
        error: classified.error,
        updatedSessionCookie,
      };
    }
  }

  const parsed = await parseJsonSafe(res);
  if (!res.ok) {
    const shouldClear = res.status === 401 || res.status === 403;
    const errPayload = normalizeBackendError(
      res.status,
      parsed,
      `Backend request failed (${res.status}).`
    );
    const clearCookie =
      shouldClear &&
      ['INVALID_TOKEN', 'ACCOUNT_NOT_FOUND', 'ACCOUNT_SUSPENDED', 'ADMIN_REQUIRED', 'AUTH_REQUIRED'].includes(
        errPayload.code
      );
    return {
      ok: false,
      status: res.status,
      error: errPayload,
      updatedSessionCookie: clearCookie ? null : updatedSessionCookie,
      clearSessionCookie: clearCookie,
    };
  }

  return {
    ok: true,
    status: res.status,
    data: parsed as T,
    updatedSessionCookie,
  };
}

export function toBffJsonResponse<T>(result: BffJsonResult<T>): NextResponse {
  const response = result.ok
    ? NextResponse.json(result.data, { status: result.status })
    : NextResponse.json({ error: result.error }, { status: result.status });

  response.headers.set('Cache-Control', 'private, no-store');

  if (result.clearSessionCookie) {
    clearSessionCookie(response);
  } else if (result.updatedSessionCookie) {
    attachSessionCookie(response, result.updatedSessionCookie);
  }

  return response;
}

export async function proxyPrivateImageFromBackend(
  backendPath: string,
  options: { requiredPermission?: AdminPermission } = {}
): Promise<NextResponse> {
  let session = await getCurrentAdminSession();
  if (!session) {
    return NextResponse.json(
      { error: { code: 'AUTH_REQUIRED', message: 'Admin authentication required.' } },
      { status: 401 }
    );
  }

  if (options.requiredPermission) {
    const role = resolveAdminRole(session.user);
    if (!hasAdminPermission(role, options.requiredPermission)) {
      return NextResponse.json(
        {
          error: {
            code: 'ADMIN_FORBIDDEN',
            message: `Your administrator role (${role || 'UNKNOWN'}) cannot inspect private bill documents.`,
          },
        },
        { status: 403 }
      );
    }
  }

  let updatedCookie: string | null = null;
  if (isJwtExpiringSoon(session.accessToken)) {
    const refreshed = await refreshAdminSession(session);
    if (!refreshed.ok) {
      const res = NextResponse.json(
        { error: { code: 'SESSION_EXPIRED', message: 'Session expired.' } },
        { status: 401 }
      );
      return clearSessionCookie(res);
    }
    session = refreshed.session;
    updatedCookie = refreshed.sealedCookie;
  }

  const fetchBinary = (token: string) =>
    fetchBackendRaw(backendPath, {
      method: 'GET',
      headers: {
        Authorization: `Bearer ${token}`,
      },
    });

  let backendRes: Response;
  try {
    backendRes = await fetchBinary(session.accessToken);
  } catch (err) {
    const classified = classifyBackendFetchError(err);
    return NextResponse.json(
      { error: classified.error },
      { status: classified.status }
    );
  }

  if (backendRes.status === 401 && !updatedCookie) {
    const refreshed = await refreshAdminSession(session);
    if (!refreshed.ok) {
      const res = NextResponse.json(
        { error: { code: 'SESSION_EXPIRED', message: 'Session expired.' } },
        { status: 401 }
      );
      return clearSessionCookie(res);
    }
    session = refreshed.session;
    updatedCookie = refreshed.sealedCookie;
    backendRes = await fetchBinary(session.accessToken);
  }

  if (!backendRes.ok) {
    const parsed = await parseJsonSafe(backendRes);
    const res = NextResponse.json(
      {
        error: normalizeBackendError(
          backendRes.status,
          parsed,
          'Could not retrieve private bill image.'
        ),
      },
      { status: backendRes.status }
    );
    if (updatedCookie) attachSessionCookie(res, updatedCookie);
    return res;
  }

  const buffer = await backendRes.arrayBuffer();
  const contentType = backendRes.headers.get('content-type') || 'application/octet-stream';
  const contentDisposition = backendRes.headers.get('content-disposition') || 'inline';

  const res = new NextResponse(buffer, {
    status: 200,
    headers: {
      'Content-Type': contentType,
      'Content-Disposition': contentDisposition,
      'X-Content-Type-Options': 'nosniff',
      'Cache-Control': 'private, no-store',
    },
  });
  if (updatedCookie) {
    attachSessionCookie(res, updatedCookie);
  }
  return res;
}

export async function checkBackendHealth(): Promise<{
  reachable: boolean;
  status: string;
  database?: string;
  version?: string;
}> {
  try {
    const res = await fetchBackendRaw('/health', { method: 'GET', timeoutMs: 5000 });
    const data = (await parseJsonSafe(res)) as Record<string, unknown> | null;
    if (!res.ok) {
      return {
        reachable: true,
        status: typeof data?.status === 'string' ? data.status : 'degraded',
        database: typeof data?.database === 'string' ? data.database : 'unavailable',
      };
    }
    return {
      reachable: true,
      status: typeof data?.status === 'string' ? data.status : 'ok',
      database: typeof data?.database === 'string' ? data.database : 'connected',
      version: typeof data?.version === 'string' ? data.version : undefined,
    };
  } catch {
    return { reachable: false, status: 'unreachable' };
  }
}
