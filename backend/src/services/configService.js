import { query } from '../db/pool.js';
import { env } from '../config/env.js';
import { ADMIN_ROLE_SET, resolveAdminRole } from '../utils/adminRbac.js';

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

export const ADS_NUMERIC_LIMITS = Object.freeze({
  appOpenFrequencyMinutes: { min: 1, max: 1440 },
  interstitialCooldownSeconds: { min: 60, max: 3600 },
  interstitialTabSwitchEveryN: { min: 1, max: 50 },
  nativeAdEveryNOrganicCards: { min: 1, max: 30 },
  rewardedFrequencyMinutes: { min: 1, max: 1440 },
  urgencyBoostDurationMinutes: { min: 1, max: 60 }
});

export const DEFAULT_OPS_THRESHOLDS = Object.freeze({
  pendingModerationWarning: 15,
  openReportsWarning: 10,
  storageUsedMbWarning: 2048,
  storageObjectsWarning: 2500,
  monthlyBandwidthMbWarning: 10240
});

let cachedAdminRoleColExists = null;

export async function hasUsersAdminRoleColumn() {
  if (cachedAdminRoleColExists !== null) return cachedAdminRoleColExists;
  try {
    const res = await query(
      `SELECT 1
       FROM information_schema.columns
       WHERE table_schema = 'public' AND table_name = 'users' AND column_name = 'admin_role'
       LIMIT 1`
    );
    cachedAdminRoleColExists = res.rows.length > 0;
  } catch {
    cachedAdminRoleColExists = false;
  }
  return cachedAdminRoleColExists;
}

export function resetAdminRoleColumnCacheForTest() {
  cachedAdminRoleColExists = null;
}

export async function getAdminRolesMap() {
  try {
    const res = await query(`SELECT value FROM remote_config WHERE key = 'admin_roles'`);
    const raw = res.rows[0]?.value;
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return {};
    return raw;
  } catch {
    return {};
  }
}

export async function resolveLiveAdminRoleForRow(row, rolesMapOverride = null) {
  if (!row?.is_admin) return null;
  if (row.admin_role && ADMIN_ROLE_SET.has(String(row.admin_role).toUpperCase())) {
    return String(row.admin_role).toUpperCase();
  }
  const hasCol = await hasUsersAdminRoleColumn();
  if (hasCol && row.admin_role === undefined) {
    try {
      const colRes = await query(`SELECT admin_role FROM users WHERE id = $1`, [row.id]);
      const directRole = colRes.rows[0]?.admin_role;
      if (directRole && ADMIN_ROLE_SET.has(String(directRole).toUpperCase())) {
        return String(directRole).toUpperCase();
      }
    } catch {
      // Fallback cleanly to remote_config map
    }
  }
  const rolesMap = rolesMapOverride || (await getAdminRolesMap());
  return resolveAdminRole({
    isAdmin: Boolean(row.is_admin),
    adminRole: row.admin_role ?? null,
    fallbackRole: rolesMap[row.id] ?? null
  });
}

export async function setAdminRoleAssignment(userId, nextRole) {
  const normalized = nextRole ? String(nextRole).toUpperCase() : null;
  const isAdmin = Boolean(normalized && ADMIN_ROLE_SET.has(normalized));
  const hasCol = await hasUsersAdminRoleColumn();

  if (hasCol) {
    await query(
      `UPDATE users
       SET is_admin = $1,
           admin_role = $2,
           updated_at = NOW()
       WHERE id = $3`,
      [isAdmin, isAdmin ? normalized : null, userId]
    );
  } else {
    await query(
      `UPDATE users
       SET is_admin = $1,
           updated_at = NOW()
       WHERE id = $2`,
      [isAdmin, userId]
    );
  }

  const currentMap = await getAdminRolesMap();
  const nextMap = { ...currentMap };
  if (isAdmin) {
    nextMap[userId] = normalized;
  } else {
    delete nextMap[userId];
  }

  await query(
    `INSERT INTO remote_config (key, value, updated_at)
     VALUES ('admin_roles', $1::jsonb, NOW())
     ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_at = NOW()`,
    [JSON.stringify(nextMap)]
  );

  return { isAdmin, adminRole: isAdmin ? normalized : null };
}

function normalizeAdsConfigObject(raw = {}) {
  const merged = {
    ...DEFAULT_ADS_CONFIG,
    liveAdsEnabled: Boolean(raw.liveAdsEnabled ?? env.admob.liveAdsEnabled),
    appOpenEnabled: Boolean(raw.appOpenEnabled ?? DEFAULT_ADS_CONFIG.appOpenEnabled),
    nativeFeedEnabled: Boolean(raw.nativeFeedEnabled ?? DEFAULT_ADS_CONFIG.nativeFeedEnabled),
    interstitialEnabled: Boolean(raw.interstitialEnabled ?? DEFAULT_ADS_CONFIG.interstitialEnabled),
    bannerEnabled: Boolean(raw.bannerEnabled ?? DEFAULT_ADS_CONFIG.bannerEnabled),
    rewardedUrgencyBoostEnabled: Boolean(
      raw.rewardedUrgencyBoostEnabled ?? env.admob.rewardedBoostEnabled
    ),
    appOpenFrequencyMinutes: Number(
      raw.appOpenFrequencyMinutes ?? DEFAULT_ADS_CONFIG.appOpenFrequencyMinutes
    ),
    interstitialCooldownSeconds: Number(
      raw.interstitialCooldownSeconds ?? DEFAULT_ADS_CONFIG.interstitialCooldownSeconds
    ),
    interstitialTabSwitchEveryN: Number(
      raw.interstitialTabSwitchEveryN ?? DEFAULT_ADS_CONFIG.interstitialTabSwitchEveryN
    ),
    nativeAdEveryNOrganicCards: Number(
      raw.nativeAdEveryNOrganicCards ?? DEFAULT_ADS_CONFIG.nativeAdEveryNOrganicCards
    ),
    rewardedFrequencyMinutes: Number(
      raw.rewardedFrequencyMinutes ?? DEFAULT_ADS_CONFIG.rewardedFrequencyMinutes
    ),
    urgencyBoostDurationMinutes: Number(
      raw.urgencyBoostDurationMinutes ?? DEFAULT_ADS_CONFIG.urgencyBoostDurationMinutes
    )
  };
  return merged;
}

export async function getAdsRemoteConfig() {
  const details = await getAdsRemoteConfigDetails();
  return details.config;
}

export async function getAdsRemoteConfigDetails() {
  try {
    const result = await query(`SELECT value, updated_at FROM remote_config WHERE key = 'ads'`);
    const row = result.rows[0];
    const dbConfig = row?.value || {};
    const config = normalizeAdsConfigObject(dbConfig);
    return {
      config,
      updatedAt: row?.updated_at ? new Date(row.updated_at).getTime() : null,
      version: Number(dbConfig.configVersion || 1)
    };
  } catch {
    return {
      config: normalizeAdsConfigObject({}),
      updatedAt: null,
      version: 1
    };
  }
}

export async function updateAdsRemoteConfig(patch) {
  const currentDetails = await getAdsRemoteConfigDetails();
  const previous = currentDetails.config;
  const next = normalizeAdsConfigObject({ ...previous, ...patch });
  const nextVersion = Math.max(1, currentDetails.version) + 1;
  const storedPayload = {
    ...next,
    configVersion: nextVersion
  };

  await query(
    `INSERT INTO remote_config (key, value, updated_at)
     VALUES ('ads', $1::jsonb, NOW())
     ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_at = NOW()`,
    [JSON.stringify(storedPayload)]
  );

  const changedFields = {};
  for (const key of Object.keys(DEFAULT_ADS_CONFIG)) {
    if (previous[key] !== next[key]) {
      changedFields[key] = {
        previous: previous[key],
        next: next[key]
      };
    }
  }

  return {
    previous,
    config: next,
    version: nextVersion,
    changedFields,
    updatedAt: Date.now()
  };
}

export async function getOpsThresholds() {
  try {
    const res = await query(`SELECT value, updated_at FROM remote_config WHERE key = 'ops_thresholds'`);
    const row = res.rows[0];
    const raw = row?.value || {};
    return {
      thresholds: {
        pendingModerationWarning: Number(
          raw.pendingModerationWarning ?? DEFAULT_OPS_THRESHOLDS.pendingModerationWarning
        ),
        openReportsWarning: Number(
          raw.openReportsWarning ?? DEFAULT_OPS_THRESHOLDS.openReportsWarning
        ),
        storageUsedMbWarning: Number(
          raw.storageUsedMbWarning ?? DEFAULT_OPS_THRESHOLDS.storageUsedMbWarning
        ),
        storageObjectsWarning: Number(
          raw.storageObjectsWarning ?? DEFAULT_OPS_THRESHOLDS.storageObjectsWarning
        ),
        monthlyBandwidthMbWarning: Number(
          raw.monthlyBandwidthMbWarning ?? DEFAULT_OPS_THRESHOLDS.monthlyBandwidthMbWarning
        )
      },
      updatedAt: row?.updated_at ? new Date(row.updated_at).getTime() : null
    };
  } catch {
    return {
      thresholds: { ...DEFAULT_OPS_THRESHOLDS },
      updatedAt: null
    };
  }
}

export async function updateOpsThresholds(patch) {
  const current = await getOpsThresholds();
  const next = {
    ...current.thresholds,
    ...patch
  };
  await query(
    `INSERT INTO remote_config (key, value, updated_at)
     VALUES ('ops_thresholds', $1::jsonb, NOW())
     ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_at = NOW()`,
    [JSON.stringify(next)]
  );
  return {
    previous: current.thresholds,
    thresholds: next,
    updatedAt: Date.now()
  };
}
