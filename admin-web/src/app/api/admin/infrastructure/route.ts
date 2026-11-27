import { NextResponse } from 'next/server';
import {
  attachSessionCookie,
  callBackendAdminJson,
  checkBackendHealth,
  toBffJsonResponse,
} from '@/lib/backend-client';
import type { InfrastructureStatus, OverviewMetrics } from '@/types/admin';

export async function GET() {
  const result = await callBackendAdminJson<InfrastructureStatus>('/v1/admin/infrastructure', {
    requiredPermission: 'view_infrastructure',
  });

  if (result.ok) {
    return toBffJsonResponse(result);
  }

  // If the connected backend host runs an earlier revision that returns 404 for
  // /v1/admin/infrastructure, compose strictly verified /health and /v1/admin/overview
  // telemetry and mark unmeasured fields explicitly as unavailable (never fabricated).
  if (result.status === 404) {
    const [health, overviewRes] = await Promise.all([
      checkBackendHealth(),
      callBackendAdminJson<{ metrics: OverviewMetrics }>('/v1/admin/overview', {
        requiredPermission: 'view_overview',
      }),
    ]);

    const overviewMetrics = overviewRes.ok ? overviewRes.data?.metrics : undefined;
    const dbConnected = health.reachable && health.database === 'connected';

    const fallbackPayload: InfrastructureStatus = {
      endpointSupported: false,
      endpointNotice:
        'Upstream backend returned 404 for GET /v1/admin/infrastructure (this backend host is running a pre-Phase 4 API). Showing verified /health telemetry; unmeasured DB size, migrations, Cloudinary usage, and thresholds are marked Unavailable.',
      backend: {
        status: health.reachable ? health.status : 'unreachable',
        service: 'shyaam-api',
        version: health.version ?? null,
        nodeEnv: null,
        isRender: null,
        backendTelemetryAvailable: false,
        startedAt: null,
        uptimeSeconds: null,
        nodeVersion: null,
        recentErrorCount: null,
        recentErrors: [],
      },
      database: {
        provider: 'PostgreSQL / Neon',
        connected: dbConnected,
        latencyMs: null,
        sizeBytes: null,
        sizeAvailable: false,
        tableCountsAvailable: false,
        tableCounts: null,
        migrationsAvailable: false,
        appliedMigrations: [],
        availableMigrationFiles: [],
        pendingMigrationFiles: [],
      },
      storage: {
        providerSummary: {
          uploadsEnabled: overviewMetrics?.uploadsEnabled ?? null,
          storageMode: overviewMetrics?.storageMode ?? null,
          uploadPreset: null,
          folder: null,
          cloudNameConfigured: null,
          credentialsConfigured: null,
          providerUsageAvailable: false,
          providerUsage: null,
          limitationReason:
            'Upstream backend does not yet expose GET /v1/admin/infrastructure; Cloudinary config and usage metrics are unavailable from this backend host.',
        },
        appMetricsAvailable: Boolean(overviewMetrics?.storageMetricsAvailable),
        pdfPageMetricsAvailable: false,
        appMetrics: overviewMetrics?.storageMetricsAvailable
          ? {
              totalFiles: overviewMetrics.storageTotalFiles ?? 0,
              imageFiles: overviewMetrics.storageImageFiles ?? 0,
              pdfFiles: overviewMetrics.storagePdfFiles ?? 0,
              totalPdfPages: null,
              totalTrackedBytes: overviewMetrics.storageTrackedBytes ?? 0,
              uploadsLast24h: null,
              failedUploadsLast7d: null,
              byProvider: null,
            }
          : null,
      },
      thresholdsAvailable: false,
      thresholds: null,
      thresholdsUpdatedAt: null,
    };

    const res = NextResponse.json(fallbackPayload, {
      status: 200,
      headers: { 'Cache-Control': 'private, no-store' },
    });
    const refreshedCookie = result.updatedSessionCookie || overviewRes.updatedSessionCookie;
    if (refreshedCookie) {
      attachSessionCookie(res, refreshedCookie);
    }
    return res;
  }

  return toBffJsonResponse(result);
}
