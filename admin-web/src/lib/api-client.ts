import type { ApiErrorDetail, ApiErrorResponse } from '@/types/admin';

export class BffApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly details?: ApiErrorDetail[];

  constructor(
    status: number,
    code: string,
    message: string,
    details?: ApiErrorDetail[]
  ) {
    super(message);
    this.name = 'BffApiError';
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

export async function bffFetch<T>(
  path: string,
  options: {
    method?: 'GET' | 'POST' | 'PATCH' | 'PUT' | 'DELETE';
    body?: unknown;
    signal?: AbortSignal;
    redirectOnUnauthorized?: boolean;
  } = {}
): Promise<T> {
  let res: Response;
  try {
    res = await fetch(path, {
      method: options.method ?? 'GET',
      signal: options.signal,
      headers: {
        Accept: 'application/json',
        ...(options.body !== undefined ? { 'Content-Type': 'application/json' } : {}),
      },
      ...(options.body !== undefined ? { body: JSON.stringify(options.body) } : {}),
    });
  } catch (err) {
    if (err instanceof Error && err.name === 'AbortError') {
      throw err;
    }
    throw new BffApiError(
      0,
      'NETWORK_ERROR',
      'Network connection interrupted while communicating with the admin server.'
    );
  }

  const text = await res.text();
  let parsed: unknown = null;
  if (text) {
    try {
      parsed = JSON.parse(text);
    } catch {
      parsed = null;
    }
  }

  if (!res.ok) {
    const errBody = parsed as Partial<ApiErrorResponse> | null;
    const code = errBody?.error?.code || `HTTP_${res.status}`;
    const message =
      errBody?.error?.message ||
      (res.status === 429
        ? 'Too many requests. Please wait briefly before trying again.'
        : `Request failed (${res.status}).`);

    if (
      res.status === 401 &&
      options.redirectOnUnauthorized !== false &&
      typeof window !== 'undefined' &&
      window.location.pathname !== '/login'
    ) {
      const next = encodeURIComponent(window.location.pathname + window.location.search);
      window.location.assign(`/login?next=${next}`);
    }

    throw new BffApiError(res.status, code, message, errBody?.error?.details);
  }

  return parsed as T;
}
