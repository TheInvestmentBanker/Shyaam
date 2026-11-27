'use client';

import React, { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  Stack,
  Switch,
  Tab,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Tabs,
  TextField,
  Typography,
} from '@mui/material';
import AnalyticsOutlinedIcon from '@mui/icons-material/AnalyticsOutlined';
import HistoryIcon from '@mui/icons-material/History';
import RefreshIcon from '@mui/icons-material/Refresh';
import RestoreIcon from '@mui/icons-material/Restore';
import SaveOutlinedIcon from '@mui/icons-material/SaveOutlined';
import TuneOutlinedIcon from '@mui/icons-material/TuneOutlined';
import WarningAmberOutlinedIcon from '@mui/icons-material/WarningAmberOutlined';
import { bffFetch, BffApiError } from '@/lib/api-client';
import { formatDateTime } from '@/lib/formatters';
import { hasAdminPermission } from '@/lib/rbac';
import type {
  AdConfigHistoryEntry,
  AdminRole,
  AdsAnalyticsSummary,
  AdsRemoteConfig,
} from '@/types/admin';
import {
  ConfirmDialog,
  EmptyState,
  ErrorBanner,
  SkeletonRows,
  SuccessBanner,
} from '@/components/StateViews';
import { Badge } from '@/components/StatusBadge';

type ToggleKey =
  | 'liveAdsEnabled'
  | 'rewardedUrgencyBoostEnabled'
  | 'nativeFeedEnabled'
  | 'bannerEnabled'
  | 'interstitialEnabled'
  | 'appOpenEnabled';

type NumericKey =
  | 'appOpenFrequencyMinutes'
  | 'interstitialCooldownSeconds'
  | 'interstitialTabSwitchEveryN'
  | 'nativeAdEveryNOrganicCards'
  | 'rewardedFrequencyMinutes'
  | 'urgencyBoostDurationMinutes';

interface FlagItem {
  key: ToggleKey;
  title: string;
  description: string;
  requiresConfirmation?: boolean;
}

interface NumericParamSpec {
  key: NumericKey;
  label: string;
  helper: string;
  min: number;
  max: number;
}

const FLAG_ITEMS: FlagItem[] = [
  {
    key: 'liveAdsEnabled',
    title: 'Live Production Ad Units',
    description:
      'Keep OFF until AdMob app review passes. When OFF, the Android client serves official Google test ad units safely.',
    requiresConfirmation: true,
  },
  {
    key: 'rewardedUrgencyBoostEnabled',
    title: 'Rewarded Urgency Boost (SSV)',
    description:
      'Enables optional Server-Side Verified urgency boost within tier. Keep OFF until policy review and SSV callback checks pass.',
    requiresConfirmation: true,
  },
  {
    key: 'nativeFeedEnabled',
    title: 'Native Feed Ads',
    description: 'Controls Shyaam_Feed_Native placement inside Home & Discover feeds.',
  },
  {
    key: 'bannerEnabled',
    title: 'Banner Ads',
    description: 'Controls reserved Shyaam_Leaderboard_Banner placement.',
  },
  {
    key: 'interstitialEnabled',
    title: 'Interstitial Ads',
    description: 'Controls Shyaam_Interstitial frequency-capped transitions.',
  },
  {
    key: 'appOpenEnabled',
    title: 'App Open Ads',
    description: 'Controls Shyaam_App_Open on foreground resume.',
  },
];

const NUMERIC_PARAMS: NumericParamSpec[] = [
  {
    key: 'appOpenFrequencyMinutes',
    label: 'App Open Cooldown (min)',
    helper: 'Min 1 – Max 1440 min (default 240)',
    min: 1,
    max: 1440,
  },
  {
    key: 'interstitialCooldownSeconds',
    label: 'Interstitial Cooldown (sec)',
    helper: 'Min 60 – Max 3600 sec (default 300)',
    min: 60,
    max: 3600,
  },
  {
    key: 'interstitialTabSwitchEveryN',
    label: 'Interstitial Tab Cadence',
    helper: 'Every N switches, 1 – 50 (default 10)',
    min: 1,
    max: 50,
  },
  {
    key: 'nativeAdEveryNOrganicCards',
    label: 'Native Feed Density',
    helper: '1 ad per N organic cards, 1 – 30 (default 7)',
    min: 1,
    max: 30,
  },
  {
    key: 'rewardedFrequencyMinutes',
    label: 'Rewarded User Cooldown (min)',
    helper: 'Min 1 – Max 1440 min (default 240)',
    min: 1,
    max: 1440,
  },
  {
    key: 'urgencyBoostDurationMinutes',
    label: 'SSV Boost Duration (min)',
    helper: 'Min 1 – Max 60 min (default 10)',
    min: 1,
    max: 60,
  },
];

export function AdConfigView({
  adminRole = 'SUPER_ADMIN',
}: {
  adminRole?: AdminRole;
}) {
  const canEditAds = hasAdminPermission(adminRole, 'edit_ads');

  const [activeTab, setActiveTab] = useState<'config' | 'analytics' | 'history'>('config');
  const [config, setConfig] = useState<AdsRemoteConfig | null>(null);
  const [numericDraft, setNumericDraft] = useState<Record<NumericKey, number> | null>(null);
  const [changeReason, setChangeReason] = useState('');
  const [loading, setLoading] = useState(true);
  const [savingKey, setSavingKey] = useState<ToggleKey | 'numeric' | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);
  const [confirmToggle, setConfirmToggle] = useState<{
    item: FlagItem;
    nextValue: boolean;
  } | null>(null);

  const [analytics, setAnalytics] = useState<AdsAnalyticsSummary | null>(null);
  const [analyticsLoading, setAnalyticsLoading] = useState(false);

  const [history, setHistory] = useState<AdConfigHistoryEntry[]>([]);
  const [historyLoading, setHistoryLoading] = useState(false);
  const [rollbackEntry, setRollbackEntry] = useState<AdConfigHistoryEntry | null>(null);
  const [rollbackReason, setRollbackReason] = useState('');
  const [rollingBack, setRollingBack] = useState(false);

  const syncDraftFromConfig = (cfg: AdsRemoteConfig) => {
    setConfig(cfg);
    setNumericDraft({
      appOpenFrequencyMinutes: cfg.appOpenFrequencyMinutes,
      interstitialCooldownSeconds: cfg.interstitialCooldownSeconds,
      interstitialTabSwitchEveryN: cfg.interstitialTabSwitchEveryN,
      nativeAdEveryNOrganicCards: cfg.nativeAdEveryNOrganicCards,
      rewardedFrequencyMinutes: cfg.rewardedFrequencyMinutes,
      urgencyBoostDurationMinutes: cfg.urgencyBoostDurationMinutes,
    });
  };

  const loadConfig = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await bffFetch<{ config: AdsRemoteConfig }>('/api/admin/ads-config');
      syncDraftFromConfig(res.config);
    } catch (err) {
      setError(
        err instanceof BffApiError ? err.message : 'Failed to load remote ad configuration.'
      );
    } finally {
      setLoading(false);
    }
  }, []);

  const loadAnalytics = useCallback(async () => {
    setAnalyticsLoading(true);
    setError(null);
    try {
      const res = await bffFetch<AdsAnalyticsSummary>('/api/admin/ads-analytics');
      setAnalytics(res);
    } catch (err) {
      setError(
        err instanceof BffApiError ? err.message : 'Failed to load advertisement analytics.'
      );
    } finally {
      setAnalyticsLoading(false);
    }
  }, []);

  const loadHistory = useCallback(async () => {
    setHistoryLoading(true);
    setError(null);
    try {
      const res = await bffFetch<{ items: AdConfigHistoryEntry[] }>(
        '/api/admin/ads-config/history'
      );
      setHistory(res.items);
    } catch (err) {
      setError(
        err instanceof BffApiError ? err.message : 'Failed to load configuration change history.'
      );
    } finally {
      setHistoryLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadConfig();
  }, [loadConfig]);

  useEffect(() => {
    if (activeTab === 'analytics' && !analytics) {
      void loadAnalytics();
    } else if (activeTab === 'history' && history.length === 0) {
      void loadHistory();
    }
  }, [activeTab, analytics, history.length, loadAnalytics, loadHistory]);

  async function applyFlagUpdate(key: ToggleKey, nextValue: boolean) {
    if (!canEditAds) return;
    setSavingKey(key);
    setError(null);
    setFeedback(null);
    try {
      const res = await bffFetch<{ config: AdsRemoteConfig }>('/api/admin/ads-config', {
        method: 'PATCH',
        body: {
          [key]: nextValue,
          ...(changeReason.trim() ? { reason: changeReason.trim() } : {}),
        },
      });
      syncDraftFromConfig(res.config);
      setFeedback(`Updated "${key}" to ${nextValue ? 'ON' : 'OFF'} (audit-logged).`);
      setConfirmToggle(null);
    } catch (err) {
      setError(
        err instanceof BffApiError ? err.message : 'Failed to update remote ad flag.'
      );
    } finally {
      setSavingKey(null);
    }
  }

  async function saveNumericParameters() {
    if (!canEditAds || !numericDraft) return;
    for (const spec of NUMERIC_PARAMS) {
      const val = numericDraft[spec.key];
      if (!Number.isInteger(val) || val < spec.min || val > spec.max) {
        setError(`${spec.label} must be an integer between ${spec.min} and ${spec.max}.`);
        return;
      }
    }
    setSavingKey('numeric');
    setError(null);
    setFeedback(null);
    try {
      const res = await bffFetch<{ config: AdsRemoteConfig }>('/api/admin/ads-config', {
        method: 'PATCH',
        body: {
          ...numericDraft,
          ...(changeReason.trim() ? { reason: changeReason.trim() } : {}),
        },
      });
      syncDraftFromConfig(res.config);
      setChangeReason('');
      setFeedback('Saved ad frequency caps and cooldowns to PostgreSQL remote_config (audit-logged).');
    } catch (err) {
      setError(
        err instanceof BffApiError ? err.message : 'Failed to save ad frequency parameters.'
      );
    } finally {
      setSavingKey(null);
    }
  }

  async function confirmRollback() {
    if (!rollbackEntry) return;
    setRollingBack(true);
    setError(null);
    setFeedback(null);
    try {
      const res = await bffFetch<{ config: AdsRemoteConfig }>(
        '/api/admin/ads-config/rollback',
        {
          method: 'POST',
          body: {
            auditEventId: rollbackEntry.id,
            reason: rollbackReason.trim(),
          },
        }
      );
      syncDraftFromConfig(res.config);
      setRollbackEntry(null);
      setRollbackReason('');
      setFeedback('Rolled back ad configuration to the selected audited snapshot.');
      await loadHistory();
    } catch (err) {
      setError(
        err instanceof BffApiError ? err.message : 'Failed to roll back ad configuration.'
      );
    } finally {
      setRollingBack(false);
    }
  }

  return (
    <Stack spacing={2.5}>
      <Stack
        direction={{ xs: 'column', sm: 'row' }}
        justifyContent="space-between"
        alignItems={{ xs: 'flex-start', sm: 'center' }}
        spacing={2}
      >
        <Box>
          <Typography variant="h1">Advertisement Control Centre</Typography>
          <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
            Remote Android AdMob feature flags, frequency caps, SSV telemetry, and versioned
            rollbacks
          </Typography>
        </Box>
        <Button
          variant="outlined"
          color="inherit"
          startIcon={<RefreshIcon />}
          disabled={loading || analyticsLoading || historyLoading}
          onClick={() => {
            if (activeTab === 'analytics') void loadAnalytics();
            else if (activeTab === 'history') void loadHistory();
            else void loadConfig();
          }}
          sx={{ borderColor: '#DCE9DF', bgcolor: 'background.paper' }}
        >
          Refresh {activeTab === 'analytics' ? 'Analytics' : activeTab === 'history' ? 'History' : 'Config'}
        </Button>
      </Stack>

      <Tabs
        value={activeTab}
        onChange={(_e, val) => setActiveTab(val)}
        sx={{ borderBottom: '1px solid #DCE9DF' }}
      >
        <Tab
          value="config"
          icon={<TuneOutlinedIcon fontSize="small" />}
          iconPosition="start"
          label="Configuration"
        />
        <Tab
          value="analytics"
          icon={<AnalyticsOutlinedIcon fontSize="small" />}
          iconPosition="start"
          label="Performance Analytics"
        />
        <Tab
          value="history"
          icon={<HistoryIcon fontSize="small" />}
          iconPosition="start"
          label="Change History & Rollback"
        />
      </Tabs>

      {feedback ? (
        <SuccessBanner message={feedback} onDismiss={() => setFeedback(null)} />
      ) : null}
      {error ? <ErrorBanner message={error} onRetry={() => void loadConfig()} /> : null}

      {activeTab === 'config' ? (
        <>
          <Alert
            severity="warning"
            variant="outlined"
            icon={<WarningAmberOutlinedIcon fontSize="small" />}
            sx={{
              bgcolor: '#FDF6E7',
              borderColor: '#F4DFB4',
              color: '#7A5311',
              borderRadius: 3,
            }}
          >
            Changes take effect immediately across Android clients via{' '}
            <code>GET /v1/ads/config</code> and are permanently audit-logged. Click-triggered ad
            refresh controls are deliberately disabled for AdMob policy compliance.
          </Alert>

          {!canEditAds ? (
            <Alert severity="info" variant="outlined">
              Read-only mode: modifying production ad switches or frequency caps requires Operations
              or Super Admin privileges.
            </Alert>
          ) : null}

          {loading && !config ? (
            <SkeletonRows rows={5} />
          ) : config ? (
            <Stack spacing={3}>
              <Stack spacing={1.5}>
                {FLAG_ITEMS.map((item) => {
                  const checked = Boolean(config[item.key]);
                  const isBusy = savingKey === item.key;
                  return (
                    <Card key={item.key}>
                      <CardContent
                        sx={{
                          p: 2.5,
                          '&:last-child': { pb: 2.5 },
                          display: 'flex',
                          alignItems: 'center',
                          justifyContent: 'space-between',
                          gap: 2,
                        }}
                      >
                        <Box sx={{ maxWidth: 680 }}>
                          <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
                            <Typography variant="subtitle2" fontWeight={700}>
                              {item.title}
                            </Typography>
                            <Chip
                              size="small"
                              label={checked ? 'ENABLED' : 'DISABLED'}
                              sx={{
                                height: 22,
                                fontSize: '0.68rem',
                                bgcolor: checked ? '#E5F3E8' : '#F0F4F1',
                                color: checked ? '#27865B' : '#53675A',
                              }}
                            />
                          </Stack>
                          <Typography
                            variant="caption"
                            color="text.secondary"
                            sx={{ mt: 0.75, display: 'block', lineHeight: 1.5 }}
                          >
                            {item.description}
                          </Typography>
                        </Box>

                        <Switch
                          checked={checked}
                          disabled={!canEditAds || savingKey !== null || isBusy}
                          color="primary"
                          slotProps={{ input: { 'aria-label': item.title } }}
                          onChange={(_e, nextVal) => {
                            if (item.requiresConfirmation && nextVal) {
                              setConfirmToggle({ item, nextValue: nextVal });
                            } else {
                              void applyFlagUpdate(item.key, nextVal);
                            }
                          }}
                        />
                      </CardContent>
                    </Card>
                  );
                })}
              </Stack>

              {numericDraft ? (
                <Card>
                  <CardContent sx={{ p: 2.5 }}>
                    <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
                      <Stack direction="row" spacing={1} alignItems="center">
                        <TuneOutlinedIcon fontSize="small" color="secondary" />
                        <Typography variant="subtitle2" fontWeight={700}>
                          Android-Enforced Frequency Caps & Cooldowns
                        </Typography>
                      </Stack>
                      {config.version ? (
                        <Chip
                          size="small"
                          variant="outlined"
                          label={`Config v${config.version}${config.updatedAt ? ` • ${formatDateTime(config.updatedAt)}` : ''}`}
                        />
                      ) : null}
                    </Stack>

                    <Box
                      sx={{
                        mt: 2,
                        display: 'grid',
                        gap: 2,
                        gridTemplateColumns: { xs: '1fr', sm: 'repeat(2, 1fr)', md: 'repeat(3, 1fr)' },
                      }}
                    >
                      {NUMERIC_PARAMS.map((param) => (
                        <TextField
                          key={param.key}
                          size="small"
                          type="number"
                          label={param.label}
                          helperText={param.helper}
                          disabled={!canEditAds || savingKey !== null}
                          value={numericDraft[param.key]}
                          slotProps={{
                            htmlInput: { min: param.min, max: param.max },
                          }}
                          onChange={(e) =>
                            setNumericDraft({
                              ...numericDraft,
                              [param.key]: Number(e.target.value),
                            })
                          }
                        />
                      ))}
                    </Box>

                    {canEditAds ? (
                      <Stack
                        direction={{ xs: 'column', sm: 'row' }}
                        spacing={1.5}
                        alignItems={{ xs: 'stretch', sm: 'center' }}
                        mt={2}
                      >
                        <TextField
                          size="small"
                          fullWidth
                          label="Change Reason (optional audit note)"
                          placeholder="e.g. Tune feed native spacing after release validation..."
                          value={changeReason}
                          onChange={(e) => setChangeReason(e.target.value)}
                          slotProps={{ htmlInput: { maxLength: 300 } }}
                        />
                        <Button
                          variant="contained"
                          startIcon={<SaveOutlinedIcon fontSize="small" />}
                          disabled={savingKey !== null}
                          onClick={() => void saveNumericParameters()}
                          sx={{ whiteSpace: 'nowrap' }}
                        >
                          {savingKey === 'numeric' ? 'Saving...' : 'Save Frequency Caps'}
                        </Button>
                      </Stack>
                    ) : null}
                  </CardContent>
                </Card>
              ) : null}
            </Stack>
          ) : null}
        </>
      ) : activeTab === 'analytics' ? (
        analyticsLoading ? (
          <SkeletonRows rows={5} />
        ) : analytics ? (
          <Stack spacing={3}>
            {/* 1. AdMob Reporting API boundary */}
            <Card>
              <CardContent sx={{ p: 2.5 }}>
                <Stack direction="row" justifyContent="space-between" alignItems="center" mb={1.5}>
                  <Typography variant="h2">Google AdMob Reporting API</Typography>
                  <Badge tone={analytics.admobReporting.configured ? 'success' : 'warning'}>
                    {analytics.admobReporting.status}
                  </Badge>
                </Stack>
                <Alert severity="info" variant="outlined">
                  {analytics.admobReporting.message}
                </Alert>
              </CardContent>
            </Card>

            {/* 2. App-Side Verified Boost Telemetry */}
            <Card>
              <CardContent sx={{ p: 2.5 }}>
                <Typography variant="h2" mb={2}>
                  Shyaam Server-Side SSV Telemetry (PostgreSQL)
                </Typography>
                <Box
                  sx={{
                    display: 'grid',
                    gap: 1.5,
                    gridTemplateColumns: { xs: 'repeat(2, 1fr)', sm: 'repeat(3, 1fr)', lg: 'repeat(6, 1fr)' },
                    mb: 2.5,
                  }}
                >
                  <MetricMini
                    label="Total Boosts"
                    value={String(analytics.appTelemetry.totalBoostTransactions)}
                  />
                  <MetricMini
                    label="SSV Verified"
                    value={String(analytics.appTelemetry.verifiedBoostTransactions)}
                  />
                  <MetricMini
                    label="Last 24h"
                    value={String(analytics.appTelemetry.boostsLast24h)}
                  />
                  <MetricMini
                    label="Last 7 Days"
                    value={String(analytics.appTelemetry.boostsLast7d)}
                  />
                  <MetricMini
                    label="Unique Requests"
                    value={String(analytics.appTelemetry.uniqueBoostedRequests)}
                  />
                  <MetricMini
                    label="Active Boosts Now"
                    value={String(analytics.appTelemetry.activeBoostsNow)}
                  />
                </Box>

                {analytics.appTelemetry.recentBoosts.length === 0 ? (
                  <Alert severity="info" variant="outlined">
                    No rewarded urgency boost transactions have been recorded yet.
                  </Alert>
                ) : (
                  <TableContainer>
                    <Table size="small" aria-label="Recent SSV boost telemetry">
                      <TableHead sx={{ bgcolor: '#F7FAF6' }}>
                        <TableRow>
                          <TableCell sx={{ fontWeight: 700 }}>Request</TableCell>
                          <TableCell sx={{ fontWeight: 700 }}>Reward Item</TableCell>
                          <TableCell sx={{ fontWeight: 700 }}>SSV</TableCell>
                          <TableCell sx={{ fontWeight: 700 }}>Granted</TableCell>
                        </TableRow>
                      </TableHead>
                      <TableBody>
                        {analytics.appTelemetry.recentBoosts.map((tx) => (
                          <TableRow key={tx.id}>
                            <TableCell>
                              <Typography variant="caption" fontWeight={700} display="block">
                                {tx.institutionName}
                              </Typography>
                              <Typography variant="caption" className="font-mono" color="text.secondary">
                                {tx.requestId.slice(0, 8)}
                              </Typography>
                            </TableCell>
                            <TableCell>
                              <Typography variant="caption">{tx.rewardItem}</Typography>
                            </TableCell>
                            <TableCell>
                              <Badge tone={tx.ssvVerified ? 'success' : 'error'}>
                                {tx.ssvVerified ? 'VERIFIED' : 'UNVERIFIED'}
                              </Badge>
                            </TableCell>
                            <TableCell>
                              <Typography variant="caption" className="tabular-nums">
                                {formatDateTime(tx.createdAt)}
                              </Typography>
                            </TableCell>
                          </TableRow>
                        ))}
                      </TableBody>
                    </Table>
                  </TableContainer>
                )}

                <Divider sx={{ my: 2 }} />
                <Stack spacing={0.5}>
                  {analytics.limitations.map((lim, idx) => (
                    <Typography key={idx} variant="caption" color="text.secondary">
                      • {lim}
                    </Typography>
                  ))}
                </Stack>
              </CardContent>
            </Card>
          </Stack>
        ) : null
      ) : historyLoading ? (
        <SkeletonRows rows={5} />
      ) : history.length === 0 ? (
        <EmptyState
          title="No ad configuration changes recorded yet"
          description="Updates and rollbacks to remote ad settings are archived here with version history."
        />
      ) : (
        <Stack spacing={1.5}>
          {history.map((entry) => {
            const changedEntries = entry.changedFields
              ? Object.entries(entry.changedFields)
              : [];
            const canRollbackSnapshot = Boolean(
              canEditAds && (entry.nextConfig || entry.previousConfig)
            );
            return (
              <Card key={entry.id}>
                <CardContent sx={{ p: 2.25 }}>
                  <Stack
                    direction={{ xs: 'column', sm: 'row' }}
                    justifyContent="space-between"
                    alignItems={{ xs: 'flex-start', sm: 'center' }}
                    gap={1}
                  >
                    <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
                      <Typography variant="subtitle2" fontWeight={700}>
                        {entry.version ? `Config v${entry.version}` : entry.eventType}
                      </Typography>
                      <Badge
                        tone={entry.rollbackFromAuditId ? 'warning' : 'info'}
                      >
                        {entry.rollbackFromAuditId ? 'ROLLBACK' : 'UPDATE'}
                      </Badge>
                      <Typography variant="caption" color="text.secondary">
                        by {entry.actorName} ({entry.actorRole})
                      </Typography>
                    </Stack>

                    <Stack direction="row" spacing={1} alignItems="center">
                      <Typography variant="caption" color="text.secondary" className="tabular-nums">
                        {formatDateTime(entry.createdAt)}
                      </Typography>
                      {canRollbackSnapshot ? (
                        <Button
                          size="small"
                          variant="outlined"
                          startIcon={<RestoreIcon fontSize="small" />}
                          onClick={() => {
                            setRollbackEntry(entry);
                            setRollbackReason('');
                          }}
                        >
                          Rollback Here
                        </Button>
                      ) : null}
                    </Stack>
                  </Stack>

                  {entry.reason ? (
                    <Typography variant="caption" color="text.primary" display="block" sx={{ mt: 0.75 }}>
                      Reason: {entry.reason}
                    </Typography>
                  ) : null}

                  {changedEntries.length > 0 ? (
                    <Stack direction="row" spacing={0.75} flexWrap="wrap" useFlexGap sx={{ mt: 1.25 }}>
                      {changedEntries.map(([field, diff]) => (
                        <Chip
                          key={field}
                          size="small"
                          variant="outlined"
                          label={`${field}: ${String(diff.previous)} → ${String(diff.next)}`}
                          sx={{ fontSize: '0.7rem', bgcolor: '#F7FAF6' }}
                        />
                      ))}
                    </Stack>
                  ) : null}
                </CardContent>
              </Card>
            );
          })}
        </Stack>
      )}

      <ConfirmDialog
        open={confirmToggle !== null}
        title={`Enable "${confirmToggle?.item.title}"?`}
        description={
          confirmToggle?.item.description ??
          'Enabling this production ad switch affects live mobile clients immediately.'
        }
        confirmLabel="Enable Flag"
        tone="primary"
        busy={savingKey !== null}
        onCancel={() => setConfirmToggle(null)}
        onConfirm={() => {
          if (confirmToggle) {
            void applyFlagUpdate(confirmToggle.item.key, confirmToggle.nextValue);
          }
        }}
      />

      <Dialog
        open={rollbackEntry !== null}
        onClose={() => !rollingBack && setRollbackEntry(null)}
        maxWidth="sm"
        fullWidth
      >
        <DialogTitle>
          Rollback Ad Config to{' '}
          {rollbackEntry?.version ? `v${rollbackEntry.version}` : 'Selected Snapshot'}?
        </DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <Typography variant="body2" color="text.secondary">
              This restores all 12 remote ad flags and frequency settings from the audited snapshot
              recorded on {formatDateTime(rollbackEntry?.createdAt)}.
            </Typography>
            <TextField
              size="small"
              label="Rollback Reason (minimum 3 characters)"
              value={rollbackReason}
              onChange={(e) => setRollbackReason(e.target.value)}
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button disabled={rollingBack} onClick={() => setRollbackEntry(null)}>
            Cancel
          </Button>
          <Button
            variant="contained"
            disabled={rollingBack || rollbackReason.trim().length < 3}
            onClick={() => void confirmRollback()}
          >
            {rollingBack ? 'Rolling back...' : 'Confirm Rollback'}
          </Button>
        </DialogActions>
      </Dialog>
    </Stack>
  );
}

function MetricMini({ label, value }: { label: string; value: string }) {
  return (
    <Box
      sx={{
        p: 1.5,
        borderRadius: 2.5,
        bgcolor: '#F7FAF6',
        border: '1px solid #DCE9DF',
      }}
    >
      <Typography variant="caption" color="text.secondary" display="block">
        {label}
      </Typography>
      <Typography variant="h6" fontWeight={700} className="tabular-nums">
        {value}
      </Typography>
    </Box>
  );
}
