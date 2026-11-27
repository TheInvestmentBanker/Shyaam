import { NextResponse } from 'next/server';
import { z } from 'zod';
import { verifySameOriginRequest } from '@/lib/csrf';
import { callBackendAdminJson, toBffJsonResponse } from '@/lib/backend-client';
import type { AdsRemoteConfig } from '@/types/admin';

const adsConfigPatchSchema = z
  .object({
    liveAdsEnabled: z.boolean().optional(),
    appOpenEnabled: z.boolean().optional(),
    nativeFeedEnabled: z.boolean().optional(),
    interstitialEnabled: z.boolean().optional(),
    bannerEnabled: z.boolean().optional(),
    rewardedUrgencyBoostEnabled: z.boolean().optional(),
    appOpenFrequencyMinutes: z.number().int().min(1).max(1440).optional(),
    interstitialCooldownSeconds: z.number().int().min(60).max(3600).optional(),
    interstitialTabSwitchEveryN: z.number().int().min(1).max(50).optional(),
    nativeAdEveryNOrganicCards: z.number().int().min(1).max(30).optional(),
    rewardedFrequencyMinutes: z.number().int().min(1).max(1440).optional(),
    urgencyBoostDurationMinutes: z.number().int().min(1).max(60).optional(),
    reason: z.string().trim().max(300).optional(),
  })
  .strict()
  .refine(
    (v) =>
      Object.entries(v).some(
        ([k, val]) => k !== 'reason' && val !== undefined
      ),
    {
      message: 'Provide at least one remote ad flag or frequency setting to update.',
    }
  );

export async function GET() {
  const result = await callBackendAdminJson<{ config: AdsRemoteConfig }>('/v1/admin/ads-config', {
    requiredPermission: 'view_ads',
  });
  return toBffJsonResponse(result);
}

export async function PATCH(request: Request) {
  const csrfFailure = verifySameOriginRequest(request);
  if (csrfFailure) return csrfFailure;

  let body: unknown;
  try {
    body = await request.json();
  } catch {
    return NextResponse.json(
      { error: { code: 'INVALID_JSON', message: 'Invalid request payload.' } },
      { status: 400 }
    );
  }

  const parsed = adsConfigPatchSchema.safeParse(body);
  if (!parsed.success) {
    return NextResponse.json(
      {
        error: {
          code: 'VALIDATION_ERROR',
          message: parsed.error.issues[0]?.message || 'Invalid ads config patch.',
        },
      },
      { status: 400 }
    );
  }

  const result = await callBackendAdminJson<{ config: AdsRemoteConfig }>('/v1/admin/ads-config', {
    method: 'PATCH',
    requiredPermission: 'edit_ads',
    body: parsed.data,
  });
  return toBffJsonResponse(result);
}
