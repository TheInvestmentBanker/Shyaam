const MAX_RECENT_ERRORS = 40;
const startedAtMs = Date.now();
const recentErrors = [];

function sanitizePath(rawUrl = '') {
  const withoutQuery = String(rawUrl || '').split('?')[0];
  return withoutQuery.slice(0, 160) || '/';
}

export function recordRuntimeError({
  method = 'UNKNOWN',
  path = '/',
  statusCode = 500,
  code = 'INTERNAL_SERVER_ERROR',
  message = 'Unexpected error'
}) {
  recentErrors.unshift({
    id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
    method: String(method || 'UNKNOWN').slice(0, 12),
    path: sanitizePath(path),
    statusCode: Number(statusCode) || 500,
    code: String(code || 'INTERNAL_SERVER_ERROR').slice(0, 64),
    message: String(message || 'Unexpected error').slice(0, 220),
    timestamp: Date.now()
  });
  if (recentErrors.length > MAX_RECENT_ERRORS) {
    recentErrors.length = MAX_RECENT_ERRORS;
  }
}

export function getRuntimeTelemetry() {
  return {
    startedAt: startedAtMs,
    uptimeSeconds: Math.max(0, Math.floor((Date.now() - startedAtMs) / 1000)),
    nodeVersion: process.version,
    recentErrorCount: recentErrors.length,
    recentErrors: recentErrors.slice(0, 15)
  };
}

export function clearRuntimeTelemetryForTest() {
  recentErrors.length = 0;
}
