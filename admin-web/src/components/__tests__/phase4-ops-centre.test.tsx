import React from 'react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { BillAttachmentViewer } from '@/components/BillAttachmentViewer';
import { AdConfigView } from '@/components/AdConfigView';
import { DashboardView } from '@/components/DashboardView';
import { InfrastructureView } from '@/components/InfrastructureView';
import { formatBytes } from '@/lib/formatters';
import type { AssistanceRequestItem } from '@/types/admin';

vi.mock('next/navigation', () => ({
  useRouter: () => ({
    replace: vi.fn(),
    refresh: vi.fn(),
  }),
  usePathname: () => '/infrastructure',
}));

function buildSampleRequest(overrides: Partial<AssistanceRequestItem> = {}): AssistanceRequestItem {
  return {
    id: '44444444-4444-4444-8444-444444444444',
    beneficiaryId: '55555555-5555-4555-8555-555555555555',
    beneficiaryPublicLabel: 'Neha',
    category: 'HEALTHCARE',
    institutionName: 'Apollo Hospital',
    billReference: 'MED-2026-1024',
    billAmount: 25000,
    outstandingAmount: 25000,
    amountConfirmedSoFar: 0,
    dueDate: Date.now() + 86_400_000 * 3,
    description: 'Diagnostic and inpatient bill.',
    city: 'Chennai',
    state: 'Tamil Nadu',
    hasDocument: true,
    documentFilename: 'bill-scan.jpg',
    imageCount: 2,
    images: [
      {
        id: '66666666-6666-4666-8666-666666666661',
        filename: 'bill-scan.jpg',
        mimeType: 'image/jpeg',
        attachmentKind: 'IMAGE',
        pdfPageCount: null,
        sizeBytes: 185000,
        uploadedAt: Date.now(),
      },
      {
        id: '66666666-6666-4666-8666-666666666662',
        filename: 'hospital-invoice.pdf',
        mimeType: 'application/pdf',
        attachmentKind: 'PDF',
        pdfPageCount: 4,
        sizeBytes: 420000,
        uploadedAt: Date.now(),
      },
    ],
    helperBillVisibility: true,
    publicVisibility: 'FIRST_NAME_ONLY',
    moderationStatus: 'PENDING_REVIEW',
    moderationNote: null,
    moderatedAt: null,
    verificationStatus: 'SUBMITTED',
    assistanceStatus: 'UNDER_REVIEW',
    urgencyTier: 'URGENT',
    urgencyScore: 84,
    boostUsed: false,
    boostActive: false,
    boostActiveUntil: null,
    createdAt: Date.now(),
    updatedAt: Date.now(),
    ...overrides,
  };
}

describe('Phase 4 UI Components', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('BillAttachmentViewer switches between images and multi-page PDFs and shows Helper Bill Visibility', async () => {
    const user = userEvent.setup();
    const request = buildSampleRequest();

    render(<BillAttachmentViewer request={request} canInspectDocuments />);

    expect(screen.getByText(/1 Image • 1 PDF \(4p\)/i)).toBeInTheDocument();
    expect(screen.getByText(/Helper Bill Visibility: Enabled \(Blocked until Approved\)/i)).toBeInTheDocument();

    // Switch to PDF attachment
    await user.click(screen.getByRole('button', { name: /PDF \(4p\)/i }));
    expect(await screen.findByTitle(/Private bill PDF hospital-invoice\.pdf/i)).toBeInTheDocument();
    expect(screen.getByText(/4 pages/i)).toBeInTheDocument();

    // Open expanded PDF modal
    await user.click(screen.getByRole('button', { name: /expand/i }));
    expect(await screen.findByTitle(/Full-screen bill PDF hospital-invoice\.pdf/i)).toBeInTheDocument();
  });

  it('BillAttachmentViewer restricts document streams for DEVELOPER role', () => {
    render(<BillAttachmentViewer request={buildSampleRequest()} canInspectDocuments={false} />);
    expect(screen.getByText(/restricted to Moderator, Operations, and Super Admin/i)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /expand/i })).not.toBeInTheDocument();
  });

  it('AdConfigView exposes editable Android frequency settings, analytics boundary, and rollback history', async () => {
    const user = userEvent.setup();
    const baseConfig = {
      liveAdsEnabled: false,
      appOpenEnabled: true,
      nativeFeedEnabled: true,
      interstitialEnabled: true,
      bannerEnabled: true,
      rewardedUrgencyBoostEnabled: false,
      appOpenFrequencyMinutes: 240,
      interstitialCooldownSeconds: 300,
      interstitialTabSwitchEveryN: 10,
      nativeAdEveryNOrganicCards: 7,
      rewardedFrequencyMinutes: 240,
      urgencyBoostDurationMinutes: 10,
      version: 3,
      updatedAt: Date.now(),
    };

    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/api/admin/ads-config' && (!init?.method || init.method === 'GET')) {
        return new Response(JSON.stringify({ config: baseConfig }), { status: 200 });
      }
      if (url === '/api/admin/ads-config' && init?.method === 'PATCH') {
        return new Response(JSON.stringify({ config: { ...baseConfig, version: 4, nativeAdEveryNOrganicCards: 9 } }), { status: 200 });
      }
      if (url === '/api/admin/ads-analytics') {
        return new Response(
          JSON.stringify({
            admobReporting: {
              configured: false,
              provider: 'ADMOB_REPORTING_API',
              status: 'NOT_CONFIGURED',
              message: 'Google AdMob Reporting API integration is not connected.',
            },
            appTelemetry: {
              totalBoostTransactions: 4,
              verifiedBoostTransactions: 4,
              boostsLast24h: 1,
              boostsLast7d: 3,
              uniqueBoostedRequests: 4,
              uniqueBoostedUsers: 3,
              activeBoostsNow: 1,
              recentBoosts: [],
            },
            activePolicy: {
              liveAdsEnabled: false,
              rewardedUrgencyBoostEnabled: false,
              configuredAdUnitSuffix: '7846374342',
              clickTriggeredRefreshAllowed: false,
            },
            limitations: ['Click-triggered refresh disabled.'],
          }),
          { status: 200 }
        );
      }
      if (url === '/api/admin/ads-config/history') {
        return new Response(
          JSON.stringify({
            items: [
              {
                id: '88888888-8888-4888-8888-888888888888',
                eventType: 'ADMIN_UPDATED_ADS_CONFIG',
                actorId: '11111111-1111-4111-8111-111111111111',
                actorName: 'Founder',
                actorRole: 'SUPER_ADMIN',
                version: 2,
                reason: 'Baseline feed density',
                changedFields: { nativeAdEveryNOrganicCards: { previous: 7, next: 8 } },
                previousConfig: baseConfig,
                nextConfig: { ...baseConfig, nativeAdEveryNOrganicCards: 8 },
                rollbackFromAuditId: null,
                createdAt: Date.now() - 3600_000,
              },
            ],
          }),
          { status: 200 }
        );
      }
      if (url === '/api/admin/ads-config/rollback' && init?.method === 'POST') {
        return new Response(
          JSON.stringify({ config: { ...baseConfig, version: 5, nativeAdEveryNOrganicCards: 8 }, rolledBackFromAuditId: '88888888-8888-4888-8888-888888888888' }),
          { status: 200 }
        );
      }
      return new Response('{}', { status: 404 });
    });

    render(<AdConfigView adminRole="SUPER_ADMIN" />);

    const nativeInput = await screen.findByLabelText(/Native Feed Density/i);
    await user.clear(nativeInput);
    await user.type(nativeInput, '9');
    await user.click(screen.getByRole('button', { name: /save frequency caps/i }));

    expect(await screen.findByRole('status')).toHaveTextContent(/Saved ad frequency caps/i);

    // Switch to Analytics tab
    await user.click(screen.getByRole('tab', { name: /performance analytics/i }));
    expect(
      await screen.findByRole('heading', { name: /Google AdMob Reporting API/i })
    ).toBeInTheDocument();
    expect(screen.getByText(/NOT_CONFIGURED/)).toBeInTheDocument();

    // Switch to History tab and test Rollback dialog
    await user.click(screen.getByRole('tab', { name: /change history/i }));
    expect(await screen.findByText(/Baseline feed density/i)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /rollback here/i }));
    await user.type(screen.getByLabelText(/rollback reason/i), 'Revert density change');
    await user.click(screen.getByRole('button', { name: /confirm rollback/i }));

    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalledWith(
        '/api/admin/ads-config/rollback',
        expect.objectContaining({ method: 'POST' })
      );
    });
  }, 15_000);

  it('InfrastructureView renders DB telemetry, unconfigured Cloudinary notice, and saves thresholds', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/api/admin/infrastructure') {
        return new Response(
          JSON.stringify({
            backend: {
              status: 'ok',
              service: 'shyaam-api',
              version: '1.0.0',
              nodeEnv: 'production',
              isRender: true,
              startedAt: Date.now() - 120_000,
              uptimeSeconds: 120,
              nodeVersion: 'v22.0.0',
              recentErrorCount: 0,
              recentErrors: [],
            },
            database: {
              provider: 'PostgreSQL / Neon',
              connected: true,
              latencyMs: 14,
              sizeBytes: 12_500_000,
              sizeAvailable: true,
              tableCounts: {
                users: 25,
                assistanceRequests: 14,
                documents: 6,
                contactConsents: 4,
                userReports: 1,
                auditEvents: 80,
              },
              appliedMigrations: [{ version: '001_initial_schema.sql', appliedAt: Date.now() }],
              availableMigrationFiles: ['001_initial_schema.sql', '006_admin_ops_centre.sql'],
              pendingMigrationFiles: ['006_admin_ops_centre.sql'],
            },
            storage: {
              providerSummary: {
                uploadsEnabled: false,
                storageMode: 'disabled',
                uploadPreset: 'shyaam_bills_signed',
                folder: 'shyaam/bills',
                cloudNameConfigured: false,
                credentialsConfigured: false,
                providerUsageAvailable: false,
                providerUsage: null,
                limitationReason: 'Cloudinary credentials are not configured in this backend runtime.',
              },
              appMetrics: {
                totalFiles: 6,
                imageFiles: 5,
                pdfFiles: 1,
                totalPdfPages: 3,
                totalTrackedBytes: 1_048_576,
                uploadsLast24h: 0,
                failedUploadsLast7d: 0,
                byProvider: { cloudinary: 1, localPrivate: 5, oracleS3: 0 },
              },
            },
            thresholds: {
              pendingModerationWarning: 15,
              openReportsWarning: 10,
              storageUsedMbWarning: 2048,
              storageObjectsWarning: 2500,
              monthlyBandwidthMbWarning: 10240,
            },
            thresholdsUpdatedAt: null,
          }),
          { status: 200 }
        );
      }
      if (url === '/api/admin/infrastructure/thresholds' && init?.method === 'PATCH') {
        return new Response(
          JSON.stringify({
            thresholds: {
              pendingModerationWarning: 20,
              openReportsWarning: 10,
              storageUsedMbWarning: 2048,
              storageObjectsWarning: 2500,
              monthlyBandwidthMbWarning: 10240,
            },
            updatedAt: Date.now(),
          }),
          { status: 200 }
        );
      }
      return new Response('{}', { status: 404 });
    });

    render(<InfrastructureView adminRole="OPERATIONS" />);

    expect(await screen.findByText(/Provider Usage API Unavailable/i)).toBeInTheDocument();
    expect(screen.getByText(/006_admin_ops_centre\.sql/)).toBeInTheDocument();

    const modAlertInput = screen.getByLabelText(/Pending Moderation Alert/i);
    await user.clear(modAlertInput);
    await user.type(modAlertInput, '20');
    await user.click(screen.getByRole('button', { name: /save warning thresholds/i }));

    expect(await screen.findByRole('status')).toHaveTextContent(/operational alert thresholds/i);
  });

  it('DashboardView labels disabled storage accurately without implying Cloudinary usage is measured', async () => {
    expect(formatBytes(0)).toBe('0 B');
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input);
      if (url === '/api/admin/overview') {
        return new Response(
          JSON.stringify({
            metrics: {
              totalUsers: 12,
              suspendedUsers: 1,
              totalRequests: 4,
              pendingVerificationRequests: 1,
              pendingReports: 0,
              mutuallyConfirmedAssistance: 2,
              activeUrgencyBoosts: 0,
              storageTotalFiles: 0,
              storageImageFiles: 0,
              storagePdfFiles: 0,
              storageTrackedBytes: 0,
              uploadsEnabled: false,
              storageMode: 'disabled',
              liveAdsEnabled: false,
              rewardedUrgencyBoostEnabled: false,
            },
            operationalAlerts: [],
          }),
          { status: 200 }
        );
      }
      if (url.startsWith('/api/health')) {
        return new Response(
          JSON.stringify({
            status: 'ok',
            backend: { reachable: true, status: 'ok', database: 'connected', version: '1.0.0' },
          }),
          { status: 200 }
        );
      }
      return new Response(JSON.stringify({ items: [] }), { status: 200 });
    });

    render(<DashboardView adminRole="SUPER_ADMIN" />);

    expect(await screen.findByText('Uploads Disabled')).toBeInTheDocument();
    expect(screen.getByText(/Cloudinary not measured/i)).toBeInTheDocument();
    expect(screen.getByText(/0 B/)).toBeInTheDocument();
  });

  it('InfrastructureView distinguishes Unavailable telemetry from genuine zeros on upstream 404 fallback', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          endpointSupported: false,
          endpointNotice: 'Upstream backend returned 404 for GET /v1/admin/infrastructure.',
          backend: {
            status: 'ok',
            service: 'shyaam-api',
            version: '1.0.0',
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
            connected: true,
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
              uploadsEnabled: false,
              storageMode: 'disabled',
              uploadPreset: null,
              folder: null,
              cloudNameConfigured: null,
              credentialsConfigured: null,
              providerUsageAvailable: false,
              providerUsage: null,
              limitationReason: 'Upstream backend does not yet expose /v1/admin/infrastructure.',
            },
            appMetricsAvailable: false,
            pdfPageMetricsAvailable: false,
            appMetrics: null,
          },
          thresholdsAvailable: false,
          thresholds: null,
          thresholdsUpdatedAt: null,
        }),
        { status: 200 }
      )
    );

    render(<InfrastructureView adminRole="DEVELOPER" />);

    expect(await screen.findByText(/Upstream backend returned 404/i)).toBeInTheDocument();
    expect(screen.getByText('Uploads Disabled')).toBeInTheDocument();
    expect(screen.getByText(/PostgreSQL row counts are unavailable/i)).toBeInTheDocument();
    expect(screen.getByText(/App-tracked PostgreSQL bill attachment metrics are unavailable/i)).toBeInTheDocument();
  });
});
