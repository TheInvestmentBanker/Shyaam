import { query } from '../db/pool.js';
import { env } from '../config/env.js';

export const DEFAULT_ADS_CONFIG = Object.freeze({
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
  urgencyBoostDurationMinutes: 10
});

export async function getAdsRemoteConfig() {
  try {
    const result = await query(`SELECT value FROM remote_config WHERE key = 'ads'`);
    const dbConfig = result.rows[0]?.value || {};
    return {
      ...DEFAULT_ADS_CONFIG,
      ...dbConfig,
      // Database remote_config takes precedence when configured by an admin; otherwise fall back to env defaults.
      liveAdsEnabled: Boolean(dbConfig.liveAdsEnabled ?? env.admob.liveAdsEnabled),
      rewardedUrgencyBoostEnabled: Boolean(
        dbConfig.rewardedUrgencyBoostEnabled ?? env.admob.rewardedBoostEnabled
      )
    };
  } catch {
    return {
      ...DEFAULT_ADS_CONFIG,
      liveAdsEnabled: env.admob.liveAdsEnabled,
      rewardedUrgencyBoostEnabled: env.admob.rewardedBoostEnabled
    };
  }
}

export async function updateAdsRemoteConfig(patch) {
  const current = await getAdsRemoteConfig();
  const next = { ...current, ...patch };
  await query(
    `INSERT INTO remote_config (key, value, updated_at)
     VALUES ('ads', $1::jsonb, NOW())
     ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_at = NOW()`,
    [JSON.stringify(next)]
  );
  return next;
}
