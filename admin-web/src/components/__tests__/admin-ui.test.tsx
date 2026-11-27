import React from 'react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { LoginForm } from '@/components/LoginForm';
import { RequestsModerationView } from '@/components/RequestsModerationView';
import { ReportsView } from '@/components/ReportsView';
import { AuditLogsView } from '@/components/AuditLogsView';
import { UsersView } from '@/components/UsersView';
import { AdConfigView } from '@/components/AdConfigView';

const replaceMock = vi.fn();
const refreshMock = vi.fn();

vi.mock('next/navigation', () => ({
  useRouter: () => ({
    replace: replaceMock,
    refresh: refreshMock,
  }),
  usePathname: () => '/requests',
}));

describe('Admin Web UI Components', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    replaceMock.mockReset();
    refreshMock.mockReset();
  });

  it('LoginForm validates email and displays server error on non-admin rejection', async () => {
    const user = userEvent.setup();
    render(<LoginForm />);

    await user.click(screen.getByRole('button', { name: /sign in to console/i }));
    expect(await screen.findByRole('alert')).toHaveTextContent(
      /valid administrator email/i
    );

    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          error: {
            code: 'ADMIN_REQUIRED',
            message: 'This account does not have server-verified ADMIN privileges.',
          },
        }),
        { status: 403 }
      )
    );

    await user.type(screen.getByLabelText(/administrator email/i), 'donor@shyaam.org');
    await user.type(screen.getByLabelText(/^password/i), 'SecretPass123');
    await user.click(screen.getByRole('button', { name: /sign in to console/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/ADMIN privileges/i);
  });

  it('RequestsModerationView loads requests, enforces note on Needs Changes, and submits Approve', async () => {
    const user = userEvent.setup();
    const requestId = '44444444-4444-4444-8444-444444444444';

    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url.startsWith('/api/admin/requests?moderationStatus=') || url === '/api/admin/requests') {
        return new Response(
          JSON.stringify({
            items: [
              {
                id: requestId,
                beneficiaryId: '55555555-5555-4555-8555-555555555555',
                beneficiaryPublicLabel: 'Neha',
                category: 'EDUCATION',
                institutionName: 'Punjabi University Patiala',
                billReference: 'FEE-2026-9910',
                billAmount: 18500,
                outstandingAmount: 18500,
                amountConfirmedSoFar: 0,
                dueDate: Date.now() + 86_400_000 * 5,
                description: 'Semester tuition fee due before exam registration.',
                city: 'Patiala',
                state: 'Punjab',
                hasDocument: true,
                documentFilename: 'tuition-bill.jpg',
                imageCount: 1,
                images: [
                  {
                    id: '66666666-6666-4666-8666-666666666666',
                    filename: 'tuition-bill.jpg',
                    mimeType: 'image/jpeg',
                    sizeBytes: 120400,
                    uploadedAt: Date.now(),
                  },
                ],
                publicVisibility: 'FIRST_NAME_ONLY',
                moderationStatus: 'PENDING_REVIEW',
                moderationNote: null,
                moderatedAt: null,
                verificationStatus: 'SUBMITTED',
                assistanceStatus: 'UNDER_REVIEW',
                urgencyTier: 'URGENT',
                urgencyScore: 82.5,
                boostUsed: false,
                boostActive: false,
                boostActiveUntil: null,
                createdAt: Date.now(),
                updatedAt: Date.now(),
              },
            ],
          }),
          { status: 200 }
        );
      }
      if (url.includes('/moderation-history')) {
        return new Response(JSON.stringify({ items: [] }), { status: 200 });
      }
      if (url.includes('/moderate') && init?.method === 'POST') {
        return new Response(
          JSON.stringify({ success: true, moderationStatus: 'APPROVED' }),
          { status: 200 }
        );
      }
      return new Response(JSON.stringify({ items: [] }), { status: 200 });
    });

    render(<RequestsModerationView />);

    expect(await screen.findAllByText('Punjabi University Patiala')).not.toHaveLength(0);
    expect(screen.getAllByText(/FEE-2026-9910/).length).toBeGreaterThan(0);

    // Requires note when requesting changes
    await user.click(screen.getByRole('button', { name: /request changes/i }));
    expect(await screen.findByRole('alert')).toHaveTextContent(/at least 5 characters/i);

    // Approving opens confirmation dialog, then submits
    await user.click(screen.getByRole('button', { name: /approve & publish/i }));
    expect(await screen.findByRole('dialog')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /confirm approved/i }));
    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalledWith(
        `/api/admin/requests/${requestId}/moderate`,
        expect.objectContaining({ method: 'POST' })
      );
    });
    expect(await screen.findByRole('status')).toHaveTextContent(/Approved/i);
  });

  it('ReportsView resolves a safety report after confirmation', async () => {
    const user = userEvent.setup();
    const reportId = '77777777-7777-4777-8777-777777777777';

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/api/admin/reports') {
        return new Response(
          JSON.stringify({
            items: [
              {
                id: reportId,
                reporterId: '88888888-8888-4888-8888-888888888888',
                reporterName: 'Arjun',
                reportedUserId: '99999999-9999-4999-8999-999999999999',
                reportedName: 'Suspicious Account',
                assistanceRequestId: null,
                reportCategory: 'PAYMENT_SOLICITATION',
                description: 'Asked donor for direct personal UPI transfer.',
                status: 'PENDING_REVIEW',
                createdAt: Date.now(),
              },
            ],
          }),
          { status: 200 }
        );
      }
      if (url.includes(`/api/admin/reports/${reportId}/status`) && init?.method === 'POST') {
        return new Response(JSON.stringify({ success: true, status: 'RESOLVED' }), {
          status: 200,
        });
      }
      return new Response('{}', { status: 404 });
    });

    render(<ReportsView />);
    expect(await screen.findByText(/Payment Solicitation/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /resolve report/i }));
    expect(await screen.findByRole('dialog')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /confirm resolve/i }));

    expect(await screen.findByRole('status')).toHaveTextContent(/RESOLVED/i);
  });

  it('AuditLogsView displays events and expands metadata', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          items: [
            {
              id: 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',
              actorId: '11111111-1111-4111-8111-111111111111',
              actorRole: 'ADMIN',
              eventType: 'ADMIN_MODERATION_APPROVED',
              targetType: 'assistance_request',
              targetId: '44444444-4444-4444-8444-444444444444',
              metadata: { decision: 'APPROVED', note: 'Verified bill' },
              createdAt: Date.now(),
            },
          ],
        }),
        { status: 200 }
      )
    );

    render(<AuditLogsView />);
    expect(await screen.findByText('Admin Moderation Approved')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /metadata/i }));
    expect(await screen.findByText(/Verified bill/)).toBeInTheDocument();
  });

  it('UsersView renders user table, guards current admin self-suspension, and suspends target user', async () => {
    const user = userEvent.setup();
    const selfId = '11111111-1111-4111-8111-111111111111';
    const targetId = '22222222-2222-4222-8222-222222222222';

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/api/admin/users') {
        return new Response(
          JSON.stringify({
            items: [
              {
                id: selfId,
                email: 'admin@shyaam.org',
                mobileNumber: '+919876543210',
                fullName: 'Asha Moderator',
                displayName: 'Asha',
                city: 'Jaipur',
                state: 'Rajasthan',
                publicVisibility: 'FIRST_NAME_ONLY',
                recognitionPreference: 'PUBLIC_DISPLAY_NAME',
                isAdmin: true,
                roles: ['DONOR', 'BENEFICIARY', 'ADMIN'],
                emailVerified: true,
                accountStatus: 'ACTIVE',
                createdAt: Date.now(),
              },
              {
                id: targetId,
                email: 'member@shyaam.org',
                mobileNumber: '+919999999999',
                fullName: 'Rohan Member',
                displayName: 'Rohan',
                city: 'Pune',
                state: 'Maharashtra',
                publicVisibility: 'FIRST_NAME_ONLY',
                recognitionPreference: 'PUBLIC_DISPLAY_NAME',
                isAdmin: false,
                roles: ['DONOR', 'BENEFICIARY'],
                emailVerified: true,
                accountStatus: 'ACTIVE',
                createdAt: Date.now(),
              },
            ],
          }),
          { status: 200 }
        );
      }
      if (url === `/api/admin/users/${targetId}/status` && init?.method === 'POST') {
        return new Response(JSON.stringify({ success: true, accountStatus: 'SUSPENDED' }), {
          status: 200,
        });
      }
      return new Response('{}', { status: 404 });
    });

    render(<UsersView currentAdminId={selfId} />);
    expect(await screen.findByText('Asha Moderator')).toBeInTheDocument();
    expect(screen.getByText('Current Admin')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^suspend$/i }));
    expect(await screen.findByRole('dialog')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /suspend account/i }));

    expect(await screen.findByRole('status')).toHaveTextContent(/SUSPENDED/i);
  });

  it('AdConfigView loads flags and requires confirmation before enabling Live Production Ad Units', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/api/admin/ads-config' && (!init?.method || init.method === 'GET')) {
        return new Response(
          JSON.stringify({
            config: {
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
            },
          }),
          { status: 200 }
        );
      }
      if (url === '/api/admin/ads-config' && init?.method === 'PATCH') {
        return new Response(
          JSON.stringify({
            config: {
              liveAdsEnabled: true,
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
            },
          }),
          { status: 200 }
        );
      }
      return new Response('{}', { status: 404 });
    });

    render(<AdConfigView />);
    const liveSwitch = await screen.findByRole('switch', { name: /live production ad units/i });
    await user.click(liveSwitch);

    expect(await screen.findByRole('dialog')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /enable flag/i }));

    expect(await screen.findByRole('status')).toHaveTextContent(/liveAdsEnabled/i);
  });
});
