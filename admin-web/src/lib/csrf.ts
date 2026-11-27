import { NextResponse } from 'next/server';

function normalizeOrigin(urlString: string): string | null {
  try {
    const parsed = new URL(urlString);
    return parsed.origin.toLowerCase();
  } catch {
    return null;
  }
}

function getExpectedOrigin(request: Request): string | null {
  const forwardedHost = request.headers.get('x-forwarded-host');
  const host = (forwardedHost || request.headers.get('host') || '').split(',')[0].trim();
  if (!host) {
    return normalizeOrigin(request.url);
  }
  const forwardedProto = request.headers.get('x-forwarded-proto')?.split(',')[0].trim();
  const fallbackProto = request.url.startsWith('https://') ? 'https' : 'http';
  const proto = forwardedProto || fallbackProto;
  return `${proto}://${host}`.toLowerCase();
}

/**
 * Defense-in-depth CSRF protection for mutating BFF API routes.
 * Rejects cross-site requests based on Sec-Fetch-Site and Origin/Referer headers.
 */
export function verifySameOriginRequest(request: Request): NextResponse | null {
  const method = request.method.toUpperCase();
  if (method === 'GET' || method === 'HEAD' || method === 'OPTIONS') {
    return null;
  }

  const fetchSite = request.headers.get('sec-fetch-site')?.toLowerCase();
  if (fetchSite && fetchSite !== 'same-origin' && fetchSite !== 'none') {
    return NextResponse.json(
      {
        error: {
          code: 'CSRF_BLOCKED',
          message: 'Cross-site state-changing requests are not allowed.',
        },
      },
      { status: 403 }
    );
  }

  const expectedOrigin = getExpectedOrigin(request);
  const originHeader = request.headers.get('origin');
  if (originHeader) {
    const normalizedOrigin = normalizeOrigin(originHeader);
    if (!normalizedOrigin || (expectedOrigin && normalizedOrigin !== expectedOrigin)) {
      return NextResponse.json(
        {
          error: {
            code: 'CSRF_ORIGIN_MISMATCH',
            message: 'Request origin does not match application host.',
          },
        },
        { status: 403 }
      );
    }
    return null;
  }

  const refererHeader = request.headers.get('referer');
  if (refererHeader) {
    const normalizedReferer = normalizeOrigin(refererHeader);
    if (!normalizedReferer || (expectedOrigin && normalizedReferer !== expectedOrigin)) {
      return NextResponse.json(
        {
          error: {
            code: 'CSRF_REFERER_MISMATCH',
            message: 'Request referer does not match application host.',
          },
        },
        { status: 403 }
      );
    }
  }

  return null;
}
