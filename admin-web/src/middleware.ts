import { NextResponse, type NextRequest } from 'next/server';
import { ADMIN_SESSION_COOKIE_NAME, unsealAdminSession } from '@/lib/session';
import { canAccessAdminRoute, resolveAdminRole } from '@/lib/rbac';

const PROTECTED_PREFIXES = [
  '/dashboard',
  '/requests',
  '/reports',
  '/users',
  '/audit-logs',
  '/ad-config',
  '/infrastructure',
];

export async function middleware(request: NextRequest) {
  const { pathname } = request.nextUrl;

  if (
    pathname.startsWith('/_next') ||
    pathname.startsWith('/api') ||
    pathname === '/favicon.ico'
  ) {
    return NextResponse.next();
  }

  const rawCookie = request.cookies.get(ADMIN_SESSION_COOKIE_NAME)?.value;
  const session = await unsealAdminSession(rawCookie);

  const isProtected = PROTECTED_PREFIXES.some(
    (prefix) => pathname === prefix || pathname.startsWith(`${prefix}/`)
  );

  if (isProtected && !session) {
    const loginUrl = new URL('/login', request.url);
    loginUrl.searchParams.set('next', pathname);
    return NextResponse.redirect(loginUrl);
  }

  if (isProtected && session) {
    const role = resolveAdminRole(session.user);
    if (!canAccessAdminRoute(role, pathname)) {
      return NextResponse.redirect(new URL('/dashboard?denied=1', request.url));
    }
  }

  if (pathname === '/login' && session) {
    return NextResponse.redirect(new URL('/dashboard', request.url));
  }

  if (pathname === '/') {
    const target = session ? '/dashboard' : '/login';
    return NextResponse.redirect(new URL(target, request.url));
  }

  return NextResponse.next();
}

export const config = {
  matcher: ['/((?!_next/static|_next/image|favicon.ico).*)'],
};
