'use client';

import React, { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Divider,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from '@mui/material';
import CloudQueueOutlinedIcon from '@mui/icons-material/CloudQueueOutlined';
import DnsOutlinedIcon from '@mui/icons-material/DnsOutlined';
import RefreshIcon from '@mui/icons-material/Refresh';
import SaveOutlinedIcon from '@mui/icons-material/SaveOutlined';
import StorageOutlinedIcon from '@mui/icons-material/StorageOutlined';
import TuneOutlinedIcon from '@mui/icons-material/TuneOutlined';
import { bffFetch, BffApiError } from '@/lib/api-client';
import {
  formatBytes,
  formatDateTime,
  formatDurationSeconds,
} from '@/lib/formatters';
import { hasAdminPermission } from '@/lib/rbac';
import type {
  AdminRole,
  InfrastructureStatus,
  OpsThresholds,
} from '@/types/admin';
import {
  ErrorBanner,
  SkeletonRows,
  SuccessBanner,
} from '@/components/StateViews';
import { Badge } from '@/components/StatusBadge';

export function InfrastructureView({
  adminRole = 'SUPER_ADMIN',
}: {
  adminRole?: AdminRole;
}) {
  const canEditThresholds = hasAdminPermission(adminRole, 'edit_thresholds');

  const [data, setData] = useState<InfrastructureStatus | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);
  const [thresholdForm, setThresholdForm] = useState<OpsThresholds | null>(null);
  const [savingThresholds, setSavingThresholds] = useState(false);

  const loadInfrastructure = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await bffFetch<InfrastructureStatus>('/api/admin/infrastructure');
      setData(res);
      setThresholdForm(res.thresholds);
    } catch (err) {
      setError(
        err instanceof BffApiError
          ? err.message
          : 'Failed to load infrastructure and storage diagnostics.'
      );
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadInfrastructure();
  }, [loadInfrastructure]);

  async function saveThresholds() {
    if (!thresholdForm) return;
    setSavingThresholds(true);
    setError(null);
    setFeedback(null);
    try {
      const res = await bffFetch<{ thresholds: OpsThresholds; updatedAt: number }>(
        '/api/admin/infrastructure/thresholds',
        {
          method: 'PATCH',
          body: thresholdForm,
        }
      );
      setThresholdForm(res.thresholds);
      setData((prev) =>
        prev
          ? {
              ...prev,
              thresholds: res.thresholds,
              thresholdsUpdatedAt: res.updatedAt,
            }
          : prev
      );
      setFeedback('Updated internal operational alert thresholds cleanly.');
    } catch (err) {
      setError(
        err instanceof BffApiError
          ? err.message
          : 'Failed to update operational warning thresholds.'
      );
    } finally {
      setSavingThresholds(false);
    }
  }

  return (
    <Stack spacing={3}>
      <Stack
        direction={{ xs: 'column', sm: 'row' }}
        justifyContent="space-between"
        alignItems={{ xs: 'flex-start', sm: 'center' }}
        spacing={2}
      >
        <Box>
          <Typography variant="h1">Storage & Infrastructure Centre</Typography>
          <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
            Backend health, PostgreSQL / Neon schema status, Cloudinary storage telemetry, and
            internal warning thresholds
          </Typography>
        </Box>
        <Button
          variant="outlined"
          color="inherit"
          startIcon={<RefreshIcon />}
          disabled={loading}
          onClick={() => void loadInfrastructure()}
          sx={{ borderColor: '#DCE9DF', bgcolor: 'background.paper' }}
        >
          Refresh Telemetry
        </Button>
      </Stack>

      {feedback ? (
        <SuccessBanner message={feedback} onDismiss={() => setFeedback(null)} />
      ) : null}
      {error ? <ErrorBanner message={error} onRetry={() => void loadInfrastructure()} /> : null}

      {loading && !data ? (
        <SkeletonRows rows={6} />
      ) : data ? (
        <Stack spacing={3}>
          {data.endpointSupported === false && data.endpointNotice ? (
            <Alert severity="warning" variant="outlined">
              {data.endpointNotice}
            </Alert>
          ) : null}

          {/* Top Health & Environment Cards */}
          <Box
            sx={{
              display: 'grid',
              gap: 2,
              gridTemplateColumns: { xs: '1fr', md: 'repeat(3, 1fr)' },
            }}
          >
            <Card>
              <CardContent>
                <Stack direction="row" justifyContent="space-between" alignItems="center" mb={1}>
                  <Stack direction="row" spacing={1} alignItems="center">
                    <DnsOutlinedIcon fontSize="small" color="primary" />
                    <Typography variant="subtitle2" fontWeight={700}>
                      Backend Service
                    </Typography>
                  </Stack>
                  <Badge tone={data.backend.status === 'ok' ? 'success' : 'error'}>
                    {data.backend.status.toUpperCase()}
                  </Badge>
                </Stack>
                <Typography variant="h5" fontWeight={700} className="tabular-nums">
                  {data.backend.version ? `v${data.backend.version}` : 'Version Unavailable'}
                  {data.backend.nodeEnv ? ` (${data.backend.nodeEnv})` : ''}
                </Typography>
                <Typography variant="caption" color="text.secondary" display="block" sx={{ mt: 0.75 }}>
                  Uptime:{' '}
                  {data.backend.uptimeSeconds !== null
                    ? formatDurationSeconds(data.backend.uptimeSeconds)
                    : 'Unavailable'}{' '}
                  • Node {data.backend.nodeVersion ?? 'Unavailable'}
                </Typography>
                <Typography variant="caption" color="text.secondary" display="block">
                  Hosting:{' '}
                  {data.backend.isRender === null
                    ? 'Unavailable'
                    : data.backend.isRender
                      ? 'Render Production'
                      : 'Local / Direct Runtime'}{' '}
                  • Recent 5xx errors:{' '}
                  {data.backend.recentErrorCount !== null
                    ? data.backend.recentErrorCount
                    : 'Unavailable'}
                </Typography>
              </CardContent>
            </Card>

            <Card>
              <CardContent>
                <Stack direction="row" justifyContent="space-between" alignItems="center" mb={1}>
                  <Stack direction="row" spacing={1} alignItems="center">
                    <StorageOutlinedIcon fontSize="small" color="secondary" />
                    <Typography variant="subtitle2" fontWeight={700}>
                      Database ({data.database.provider})
                    </Typography>
                  </Stack>
                  <Badge tone={data.database.connected ? 'success' : 'error'}>
                    {data.database.connected ? 'CONNECTED' : 'UNAVAILABLE'}
                  </Badge>
                </Stack>
                <Typography variant="h5" fontWeight={700} className="tabular-nums">
                  {data.database.latencyMs !== null
                    ? `${data.database.latencyMs} ms query`
                    : data.database.connected
                      ? 'Connected (latency unavailable)'
                      : 'Latency Unavailable'}
                </Typography>
                <Typography variant="caption" color="text.secondary" display="block" sx={{ mt: 0.75 }}>
                  DB Size:{' '}
                  {data.database.sizeAvailable && data.database.sizeBytes !== null
                    ? formatBytes(data.database.sizeBytes)
                    : 'Unavailable / not exposed by DB role'}
                </Typography>
                <Typography variant="caption" color="text.secondary" display="block">
                  Migrations:{' '}
                  {data.database.migrationsAvailable === false
                    ? 'Unavailable'
                    : `${data.database.appliedMigrations.length} applied • ${data.database.pendingMigrationFiles.length} pending`}
                </Typography>
              </CardContent>
            </Card>

            <Card>
              <CardContent>
                <Stack direction="row" justifyContent="space-between" alignItems="center" mb={1}>
                  <Stack direction="row" spacing={1} alignItems="center">
                    <CloudQueueOutlinedIcon fontSize="small" color="info" />
                    <Typography variant="subtitle2" fontWeight={700}>
                      Private Bill Storage
                    </Typography>
                  </Stack>
                  <Badge
                    tone={
                      data.storage.providerSummary.uploadsEnabled === null
                        ? 'neutral'
                        : data.storage.providerSummary.uploadsEnabled
                          ? 'success'
                          : 'warning'
                    }
                  >
                    {data.storage.providerSummary.uploadsEnabled === null
                      ? 'STATUS UNAVAILABLE'
                      : data.storage.providerSummary.uploadsEnabled
                        ? 'UPLOADS ON'
                        : 'UPLOADS OFF'}
                  </Badge>
                </Stack>
                <Typography variant="h5" fontWeight={700} className="tabular-nums">
                  {data.storage.providerSummary.uploadsEnabled === false ||
                  data.storage.providerSummary.storageMode === 'disabled'
                    ? 'Uploads Disabled'
                    : data.storage.providerSummary.storageMode ?? 'Mode Unavailable'}
                </Typography>
                <Typography variant="caption" color="text.secondary" display="block" sx={{ mt: 0.75 }}>
                  Mode: {data.storage.providerSummary.storageMode ?? 'Unavailable'} • Preset:{' '}
                  {data.storage.providerSummary.uploadPreset ?? 'Unavailable'} • Folder:{' '}
                  {data.storage.providerSummary.folder ?? 'Unavailable'}
                </Typography>
                <Typography variant="caption" color="text.secondary" display="block">
                  Tracked DB Files:{' '}
                  {data.storage.appMetrics
                    ? `${data.storage.appMetrics.totalFiles} (${formatBytes(
                        data.storage.appMetrics.totalTrackedBytes
                      )})`
                    : 'Unavailable'}
                </Typography>
              </CardContent>
            </Card>
          </Box>

          {/* Cloudinary Usage vs App-Tracked Breakdown */}
          <Card>
            <CardContent sx={{ p: 2.5 }}>
              <Stack spacing={2}>
                <Typography variant="h2">Cloudinary & Bill Attachment Storage</Typography>

                {!data.storage.providerSummary.providerUsageAvailable ? (
                  <Alert severity="info" variant="outlined">
                    <strong>Provider Usage API Unavailable:</strong>{' '}
                    {data.storage.providerSummary.limitationReason ||
                      'Cloudinary provider usage metrics are unavailable in this runtime. App-tracked PostgreSQL attachment metrics below remain live.'}
                  </Alert>
                ) : data.storage.providerSummary.providerUsage ? (
                  <Box
                    sx={{
                      display: 'grid',
                      gap: 1.5,
                      gridTemplateColumns: { xs: 'repeat(2, 1fr)', sm: 'repeat(4, 1fr)' },
                    }}
                  >
                    <StatBox
                      label="Cloudinary Plan"
                      value={data.storage.providerSummary.providerUsage.plan ?? 'Configured'}
                    />
                    <StatBox
                      label="Provider Storage"
                      value={
                        data.storage.providerSummary.providerUsage.storageUsedBytes !== null
                          ? formatBytes(data.storage.providerSummary.providerUsage.storageUsedBytes)
                          : 'Unavailable'
                      }
                    />
                    <StatBox
                      label="Monthly Bandwidth"
                      value={
                        data.storage.providerSummary.providerUsage.bandwidthUsedBytes !== null
                          ? formatBytes(data.storage.providerSummary.providerUsage.bandwidthUsedBytes)
                          : 'Unavailable'
                      }
                    />
                    <StatBox
                      label="Provider Objects"
                      value={String(data.storage.providerSummary.providerUsage.objectsUsed ?? '—')}
                    />
                  </Box>
                ) : null}

                <Divider />

                <Typography variant="subtitle2" fontWeight={700}>
                  App-Tracked Bill Attachment Telemetry (PostgreSQL)
                </Typography>
                {data.storage.appMetrics ? (
                  <>
                    <Box
                      sx={{
                        display: 'grid',
                        gap: 1.5,
                        gridTemplateColumns: { xs: 'repeat(2, 1fr)', sm: 'repeat(3, 1fr)', lg: 'repeat(6, 1fr)' },
                      }}
                    >
                      <StatBox label="Total Documents" value={String(data.storage.appMetrics.totalFiles)} />
                      <StatBox label="Bill Images" value={String(data.storage.appMetrics.imageFiles)} />
                      <StatBox
                        label="PDF Bills / Pages"
                        value={
                          data.storage.appMetrics.totalPdfPages !== null
                            ? `${data.storage.appMetrics.pdfFiles} / ${data.storage.appMetrics.totalPdfPages}p`
                            : `${data.storage.appMetrics.pdfFiles} / pages unavailable`
                        }
                      />
                      <StatBox
                        label="Tracked Size"
                        value={formatBytes(data.storage.appMetrics.totalTrackedBytes)}
                      />
                      <StatBox
                        label="Uploads (Last 24h)"
                        value={
                          data.storage.appMetrics.uploadsLast24h !== null
                            ? String(data.storage.appMetrics.uploadsLast24h)
                            : 'Unavailable'
                        }
                      />
                      <StatBox
                        label="Upload Failures (7d)"
                        value={
                          data.storage.appMetrics.failedUploadsLast7d !== null
                            ? String(data.storage.appMetrics.failedUploadsLast7d)
                            : 'Unavailable'
                        }
                      />
                    </Box>

                    {data.storage.appMetrics.byProvider ? (
                      <Stack direction="row" spacing={1} flexWrap="wrap">
                        <Chip
                          size="small"
                          variant="outlined"
                          label={`Cloudinary rows: ${data.storage.appMetrics.byProvider.cloudinary}`}
                        />
                        <Chip
                          size="small"
                          variant="outlined"
                          label={`Local Private rows: ${data.storage.appMetrics.byProvider.localPrivate}`}
                        />
                        <Chip
                          size="small"
                          variant="outlined"
                          label={`Oracle S3 rows: ${data.storage.appMetrics.byProvider.oracleS3}`}
                        />
                      </Stack>
                    ) : null}
                  </>
                ) : (
                  <Alert severity="info" variant="outlined">
                    App-tracked PostgreSQL bill attachment metrics are unavailable.
                  </Alert>
                )}
              </Stack>
            </CardContent>
          </Card>

          {/* Database & Migrations */}
          <Box
            sx={{
              display: 'grid',
              gap: 3,
              gridTemplateColumns: { xs: '1fr', lg: 'repeat(2, 1fr)' },
            }}
          >
            <Card>
              <CardContent sx={{ p: 2.5 }}>
                <Typography variant="h2" mb={1.5}>
                  PostgreSQL Migrations & Row Counts
                </Typography>
                {data.database.tableCounts ? (
                  <Box
                    sx={{
                      display: 'grid',
                      gap: 1.25,
                      gridTemplateColumns: 'repeat(3, 1fr)',
                      mb: 2,
                    }}
                  >
                    <StatBox label="Users" value={String(data.database.tableCounts.users)} />
                    <StatBox
                      label="Requests"
                      value={String(data.database.tableCounts.assistanceRequests)}
                    />
                    <StatBox label="Documents" value={String(data.database.tableCounts.documents)} />
                    <StatBox label="Consents" value={String(data.database.tableCounts.contactConsents)} />
                    <StatBox label="Reports" value={String(data.database.tableCounts.userReports)} />
                    <StatBox label="Audit Events" value={String(data.database.tableCounts.auditEvents)} />
                  </Box>
                ) : (
                  <Alert severity="info" variant="outlined" sx={{ mb: 2 }}>
                    PostgreSQL row counts are unavailable.
                  </Alert>
                )}

                <Typography variant="caption" fontWeight={700} color="text.secondary" display="block" mb={1}>
                  Migration Status (read-only — never executed from Admin Web)
                </Typography>
                {data.database.migrationsAvailable === false ||
                data.database.availableMigrationFiles.length === 0 ? (
                  <Alert severity="info" variant="outlined">
                    Schema migration inventory is unavailable from this backend response.
                  </Alert>
                ) : (
                  <Stack spacing={0.75}>
                    {data.database.availableMigrationFiles.map((file) => {
                      const applied = data.database.appliedMigrations.find((m) => m.version === file);
                      return (
                        <Stack
                          key={file}
                          direction="row"
                          justifyContent="space-between"
                          alignItems="center"
                          sx={{
                            px: 1.25,
                            py: 0.75,
                            borderRadius: 2,
                            bgcolor: '#F7FAF6',
                            border: '1px solid #DCE9DF',
                          }}
                        >
                          <Typography variant="caption" className="font-mono">
                            {file}
                          </Typography>
                          <Badge tone={applied ? 'success' : 'warning'}>
                            {applied ? 'APPLIED' : 'PENDING'}
                          </Badge>
                        </Stack>
                      );
                    })}
                  </Stack>
                )}
              </CardContent>
            </Card>

            {/* Recent Runtime Errors */}
            <Card>
              <CardContent sx={{ p: 2.5 }}>
                <Typography variant="h2" mb={1.5}>
                  Recent Backend Error Telemetry
                </Typography>
                {data.backend.backendTelemetryAvailable === false ? (
                  <Alert severity="info" variant="outlined">
                    Runtime error buffer is unavailable from this backend response.
                  </Alert>
                ) : data.backend.recentErrors.length === 0 ? (
                  <Alert severity="success" variant="outlined">
                    Zero unhandled 5xx backend errors recorded in current runtime buffer.
                  </Alert>
                ) : (
                  <TableContainer>
                    <Table size="small" aria-label="Recent backend runtime errors">
                      <TableHead sx={{ bgcolor: '#F7FAF6' }}>
                        <TableRow>
                          <TableCell sx={{ fontWeight: 700 }}>Route</TableCell>
                          <TableCell sx={{ fontWeight: 700 }}>Code</TableCell>
                          <TableCell sx={{ fontWeight: 700 }}>Time</TableCell>
                        </TableRow>
                      </TableHead>
                      <TableBody>
                        {data.backend.recentErrors.map((errItem) => (
                          <TableRow key={errItem.id}>
                            <TableCell>
                              <Typography variant="caption" className="font-mono" display="block">
                                {errItem.method} {errItem.path}
                              </Typography>
                              <Typography variant="caption" color="text.secondary">
                                {errItem.message}
                              </Typography>
                            </TableCell>
                            <TableCell>
                              <Badge tone="error">
                                {errItem.statusCode} {errItem.code}
                              </Badge>
                            </TableCell>
                            <TableCell>
                              <Typography variant="caption" className="tabular-nums">
                                {formatDateTime(errItem.timestamp)}
                              </Typography>
                            </TableCell>
                          </TableRow>
                        ))}
                      </TableBody>
                    </Table>
                  </TableContainer>
                )}
              </CardContent>
            </Card>
          </Box>

          {/* Internal Warning Thresholds */}
          {thresholdForm ? (
            <Card>
              <CardContent sx={{ p: 2.5 }}>
                <Stack direction="row" spacing={1} alignItems="center" mb={1}>
                  <TuneOutlinedIcon fontSize="small" color="secondary" />
                  <Typography variant="h2">Internal Operational Warning Thresholds</Typography>
                </Stack>
                <Alert severity="warning" variant="outlined" sx={{ mb: 2 }}>
                  These thresholds trigger internal Operations Centre alert badges only; they are
                  not enforced as quotas by Cloudinary or Render.
                </Alert>

                <Box
                  sx={{
                    display: 'grid',
                    gap: 2,
                    gridTemplateColumns: { xs: '1fr', sm: 'repeat(2, 1fr)', md: 'repeat(5, 1fr)' },
                  }}
                >
                  <TextField
                    size="small"
                    type="number"
                    label="Pending Moderation Alert"
                    disabled={!canEditThresholds || savingThresholds}
                    value={thresholdForm.pendingModerationWarning}
                    onChange={(e) =>
                      setThresholdForm({
                        ...thresholdForm,
                        pendingModerationWarning: Number(e.target.value) || 1,
                      })
                    }
                  />
                  <TextField
                    size="small"
                    type="number"
                    label="Open Reports Alert"
                    disabled={!canEditThresholds || savingThresholds}
                    value={thresholdForm.openReportsWarning}
                    onChange={(e) =>
                      setThresholdForm({
                        ...thresholdForm,
                        openReportsWarning: Number(e.target.value) || 1,
                      })
                    }
                  />
                  <TextField
                    size="small"
                    type="number"
                    label="Tracked Storage Warn (MB)"
                    disabled={!canEditThresholds || savingThresholds}
                    value={thresholdForm.storageUsedMbWarning}
                    onChange={(e) =>
                      setThresholdForm({
                        ...thresholdForm,
                        storageUsedMbWarning: Number(e.target.value) || 10,
                      })
                    }
                  />
                  <TextField
                    size="small"
                    type="number"
                    label="Bill Objects Warn"
                    disabled={!canEditThresholds || savingThresholds}
                    value={thresholdForm.storageObjectsWarning}
                    onChange={(e) =>
                      setThresholdForm({
                        ...thresholdForm,
                        storageObjectsWarning: Number(e.target.value) || 10,
                      })
                    }
                  />
                  <TextField
                    size="small"
                    type="number"
                    label="Monthly Bandwidth Warn (MB)"
                    disabled={!canEditThresholds || savingThresholds}
                    value={thresholdForm.monthlyBandwidthMbWarning}
                    onChange={(e) =>
                      setThresholdForm({
                        ...thresholdForm,
                        monthlyBandwidthMbWarning: Number(e.target.value) || 50,
                      })
                    }
                  />
                </Box>

                {canEditThresholds ? (
                  <Stack direction="row" justifyContent="space-between" alignItems="center" mt={2}>
                    <Typography variant="caption" color="text.secondary">
                      Last updated: {formatDateTime(data.thresholdsUpdatedAt)}
                    </Typography>
                    <Button
                      variant="contained"
                      startIcon={<SaveOutlinedIcon fontSize="small" />}
                      disabled={savingThresholds}
                      onClick={() => void saveThresholds()}
                    >
                      {savingThresholds ? 'Saving...' : 'Save Warning Thresholds'}
                    </Button>
                  </Stack>
                ) : null}
              </CardContent>
            </Card>
          ) : data.thresholdsAvailable === false ? (
            <Card>
              <CardContent sx={{ p: 2.5 }}>
                <Typography variant="h2" mb={1}>
                  Internal Operational Warning Thresholds
                </Typography>
                <Alert severity="info" variant="outlined">
                  Threshold settings are unavailable until the connected backend supports{' '}
                  <code>/v1/admin/infrastructure</code>.
                </Alert>
              </CardContent>
            </Card>
          ) : null}
        </Stack>
      ) : null}
    </Stack>
  );
}

function StatBox({ label, value }: { label: string; value: string }) {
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
      <Typography variant="subtitle1" fontWeight={700} className="tabular-nums" sx={{ mt: 0.4 }}>
        {value}
      </Typography>
    </Box>
  );
}
