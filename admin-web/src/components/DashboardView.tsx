'use client';

import React, { useCallback, useEffect, useState } from 'react';
import Link from 'next/link';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Card from '@mui/material/Card';
import CardActionArea from '@mui/material/CardActionArea';
import CardContent from '@mui/material/CardContent';
import Chip from '@mui/material/Chip';
import Divider from '@mui/material/Divider';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import ArrowForwardIcon from '@mui/icons-material/ArrowForward';
import CheckCircleOutlineIcon from '@mui/icons-material/CheckCircleOutline';
import FactCheckOutlinedIcon from '@mui/icons-material/FactCheckOutlined';
import FlagOutlinedIcon from '@mui/icons-material/FlagOutlined';
import GroupOutlinedIcon from '@mui/icons-material/GroupOutlined';
import HistoryEduOutlinedIcon from '@mui/icons-material/HistoryEduOutlined';
import MonitorHeartOutlinedIcon from '@mui/icons-material/MonitorHeartOutlined';
import RefreshIcon from '@mui/icons-material/Refresh';
import CloudQueueOutlinedIcon from '@mui/icons-material/CloudQueueOutlined';
import CampaignOutlinedIcon from '@mui/icons-material/CampaignOutlined';
import Alert from '@mui/material/Alert';
import { bffFetch, BffApiError } from '@/lib/api-client';
import { hasAdminPermission } from '@/lib/rbac';
import {
  formatBytes,
  formatDateTime,
  formatEventLabel,
  formatInr,
  getReportCategoryLabel,
} from '@/lib/formatters';
import type {
  AdminRole,
  AssistanceRequestItem,
  AuditEventItem,
  OperationalAlert,
  OverviewMetrics,
  SafetyReportItem,
} from '@/types/admin';
import {
  ErrorBanner,
  SkeletonCards,
  SkeletonRows,
} from '@/components/StateViews';
import {
  ModerationStatusBadge,
  ReportStatusBadge,
  UrgencyBadge,
} from '@/components/StatusBadge';

interface HealthPayload {
  status: string;
  backend: {
    reachable: boolean;
    status: string;
    database?: string;
    version?: string;
  };
}

export function DashboardView({
  adminRole = 'SUPER_ADMIN',
  deniedNotice = false,
}: {
  adminRole?: AdminRole;
  deniedNotice?: boolean;
}) {
  const canViewAudits = hasAdminPermission(adminRole, 'view_audit_logs');
  const canViewInfra = hasAdminPermission(adminRole, 'view_infrastructure');
  const canViewAds = hasAdminPermission(adminRole, 'view_ads');

  const [metrics, setMetrics] = useState<OverviewMetrics | null>(null);
  const [operationalAlerts, setOperationalAlerts] = useState<OperationalAlert[]>([]);
  const [pendingRequests, setPendingRequests] = useState<AssistanceRequestItem[]>([]);
  const [openReports, setOpenReports] = useState<SafetyReportItem[]>([]);
  const [recentAudits, setRecentAudits] = useState<AuditEventItem[]>([]);
  const [health, setHealth] = useState<HealthPayload | null>(null);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadDashboard = useCallback(async (isRefresh = false) => {
    if (isRefresh) setRefreshing(true);
    else setLoading(true);
    setError(null);

    try {
      const [overviewRes, requestsRes, reportsRes, auditsRes, healthRes] =
        await Promise.all([
          bffFetch<{ metrics: OverviewMetrics; operationalAlerts?: OperationalAlert[] }>(
            '/api/admin/overview'
          ),
          bffFetch<{ items: AssistanceRequestItem[] }>(
            '/api/admin/requests?moderationStatus=PENDING_REVIEW'
          ),
          bffFetch<{ items: SafetyReportItem[] }>('/api/admin/reports'),
          canViewAudits
            ? bffFetch<{ items: AuditEventItem[] }>('/api/admin/audit-logs')
            : Promise.resolve({ items: [] }),
          bffFetch<HealthPayload>('/api/health', { redirectOnUnauthorized: false }),
        ]);

      setMetrics(overviewRes.metrics);
      setOperationalAlerts(overviewRes.operationalAlerts ?? []);
      setPendingRequests(requestsRes.items.slice(0, 5));
      setOpenReports(
        reportsRes.items
          .filter((r) => r.status === 'PENDING_REVIEW' || r.status === 'INVESTIGATING')
          .slice(0, 5)
      );
      setRecentAudits(auditsRes.items.slice(0, 6));
      setHealth(healthRes);
    } catch (err) {
      if (err instanceof BffApiError) {
        setError(err.message);
      } else {
        setError('Unable to load administration telemetry. Please retry.');
      }
    } finally {
      setLoading(false);
      setRefreshing(false);
    }
  }, [canViewAudits]);

  useEffect(() => {
    void loadDashboard(false);
  }, [loadDashboard]);

  return (
    <Stack spacing={3}>
      <Stack
        direction={{ xs: 'column', sm: 'row' }}
        justifyContent="space-between"
        alignItems={{ xs: 'flex-start', sm: 'center' }}
        spacing={2}
      >
        <Box>
          <Typography variant="h1">Operations Overview</Typography>
          <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
            Live platform telemetry, pending human moderation, and safety queue status
          </Typography>
        </Box>

        <Stack direction="row" spacing={1.5} alignItems="center" flexWrap="wrap">
          {health ? (
            <Chip
              size="small"
              variant="outlined"
              icon={<MonitorHeartOutlinedIcon fontSize="small" />}
              label={`API: ${
                health.backend.reachable
                  ? `${health.backend.status} (DB: ${health.backend.database ?? 'unknown'})`
                  : 'unreachable'
              }`}
              sx={{
                bgcolor:
                  health.backend.reachable && health.backend.status === 'ok'
                    ? '#E5F3E8'
                    : '#FDF6E7',
                color:
                  health.backend.reachable && health.backend.status === 'ok'
                    ? '#27865B'
                    : '#A87216',
                borderColor:
                  health.backend.reachable && health.backend.status === 'ok'
                    ? '#C5E3CE'
                    : '#F4DFB4',
              }}
            />
          ) : null}

          <Button
            variant="outlined"
            color="inherit"
            startIcon={<RefreshIcon />}
            disabled={loading || refreshing}
            onClick={() => void loadDashboard(true)}
            sx={{ borderColor: '#DCE9DF', bgcolor: 'background.paper' }}
          >
            Refresh
          </Button>
        </Stack>
      </Stack>

      {deniedNotice ? (
        <Alert severity="warning" variant="outlined">
          That Operations Centre section requires elevated privileges not assigned to your role (
          {adminRole}).
        </Alert>
      ) : null}

      {error ? <ErrorBanner message={error} onRetry={() => void loadDashboard(true)} /> : null}

      {operationalAlerts.length > 0 ? (
        <Stack spacing={1}>
          {operationalAlerts.map((item) => (
            <Alert
              key={item.id}
              severity={item.severity}
              variant="outlined"
              action={
                item.href ? (
                  <Button component={Link} href={item.href} size="small" color="inherit">
                    Inspect
                  </Button>
                ) : undefined
              }
            >
              <strong>{item.title}:</strong> {item.detail}
            </Alert>
          ))}
        </Stack>
      ) : null}

      {loading && !metrics ? (
        <Stack spacing={3}>
          <SkeletonCards count={6} />
          <SkeletonRows rows={4} />
        </Stack>
      ) : metrics ? (
        <>
          <Box
            aria-label="Platform telemetry metrics"
            sx={{
              display: 'grid',
              gap: 2,
              gridTemplateColumns: {
                xs: '1fr',
                sm: 'repeat(2, 1fr)',
                lg: 'repeat(4, 1fr)',
              },
            }}
          >
            <MetricCard
              label="Pending Verification"
              value={metrics.pendingVerificationRequests}
              subtitle={`${metrics.totalRequests} total assistance requests`}
              Icon={FactCheckOutlinedIcon}
              color={metrics.pendingVerificationRequests > 0 ? '#B57B18' : '#27865B'}
              href="/requests?status=PENDING_REVIEW"
            />
            <MetricCard
              label="Open Safety Reports"
              value={metrics.pendingReports}
              subtitle="Pending review or investigating"
              Icon={FlagOutlinedIcon}
              color={metrics.pendingReports > 0 ? '#C65353' : '#27865B'}
              href="/reports"
            />
            <MetricCard
              label="Registered Users"
              value={metrics.totalUsers}
              subtitle={`${metrics.suspendedUsers} suspended accounts`}
              Icon={GroupOutlinedIcon}
              color="#285B40"
              href="/users"
            />
            <MetricCard
              label="Confirmed Settlements"
              value={metrics.mutuallyConfirmedAssistance}
              subtitle={`${metrics.activeUrgencyBoosts} active urgency boosts`}
              Icon={CheckCircleOutlineIcon}
              color="#27865B"
              href="/requests?status=APPROVED"
            />
          </Box>

          <Box
            sx={{
              display: 'grid',
              gap: 2,
              gridTemplateColumns: { xs: '1fr', sm: 'repeat(3, 1fr)' },
            }}
          >
            <Card>
              <CardContent>
                <Stack direction="row" justifyContent="space-between" alignItems="center">
                  <Typography variant="caption" fontWeight={700} color="text.secondary">
                    REQUESTS BREAKDOWN
                  </Typography>
                  <FactCheckOutlinedIcon fontSize="small" sx={{ color: '#42A866' }} />
                </Stack>
                <Typography variant="h4" fontWeight={700} className="tabular-nums" sx={{ mt: 1 }}>
                  {metrics.totalRequests}
                </Typography>
                <Typography variant="caption" color="text.secondary" sx={{ mt: 0.5, display: 'block' }}>
                  {metrics.approvedRequests ?? 0} approved • {metrics.rejectedRequests ?? 0} rejected •{' '}
                  {metrics.pendingConnections ?? 0} pending contacts
                </Typography>
              </CardContent>
            </Card>
            <Card>
              <CardContent>
                <Stack direction="row" justifyContent="space-between" alignItems="center">
                  <Typography variant="caption" fontWeight={700} color="text.secondary">
                    BILL STORAGE & UPLOADS
                  </Typography>
                  <CloudQueueOutlinedIcon fontSize="small" sx={{ color: '#2D79A8' }} />
                </Stack>
                <Typography
                  variant="h4"
                  fontWeight={700}
                  className="tabular-nums"
                  sx={{
                    mt: 1,
                    color:
                      metrics.uploadsEnabled === false || metrics.storageMode === 'disabled'
                        ? '#A87216'
                        : '#285B40',
                  }}
                >
                  {metrics.uploadsEnabled === false || metrics.storageMode === 'disabled'
                    ? 'Uploads Disabled'
                    : metrics.storageTotalFiles !== undefined
                      ? `${metrics.storageTotalFiles} tracked`
                      : metrics.uploadsEnabled
                        ? 'Uploads Enabled'
                        : 'Status Unavailable'}
                </Typography>
                <Typography variant="caption" color="text.secondary" sx={{ mt: 0.5, display: 'block' }}>
                  {metrics.uploadsEnabled === false || metrics.storageMode === 'disabled'
                    ? metrics.storageTotalFiles !== undefined
                      ? `Mode: ${metrics.storageMode ?? 'disabled'} • Cloudinary not measured • ${metrics.storageTotalFiles} DB rows (${metrics.storageImageFiles ?? 0} img, ${metrics.storagePdfFiles ?? 0} PDF, ${formatBytes(metrics.storageTrackedBytes ?? 0)})`
                      : `Mode: ${metrics.storageMode ?? 'disabled'} • Cloudinary & attachment counts not measured on Overview`
                    : metrics.storageTotalFiles !== undefined
                      ? `Mode: ${metrics.storageMode ?? 'active'} • ${metrics.storageImageFiles ?? 0} img • ${metrics.storagePdfFiles ?? 0} PDF • ${formatBytes(metrics.storageTrackedBytes ?? 0)} DB tracked`
                      : 'Attachment counts & Cloudinary usage unavailable on Overview endpoint'}
                </Typography>
                {canViewInfra ? (
                  <Button component={Link} href="/infrastructure" size="small" sx={{ mt: 0.75, px: 0 }}>
                    Open Infrastructure Centre
                  </Button>
                ) : null}
              </CardContent>
            </Card>
            <Card>
              <CardContent>
                <Stack direction="row" justifyContent="space-between" alignItems="center">
                  <Typography variant="caption" fontWeight={700} color="text.secondary">
                    AD & SSV BOOST STATUS
                  </Typography>
                  <CampaignOutlinedIcon fontSize="small" sx={{ color: '#267A49' }} />
                </Stack>
                <Typography
                  variant="h4"
                  fontWeight={700}
                  className="tabular-nums"
                  sx={{ mt: 1, color: '#285B40' }}
                >
                  {metrics.activeUrgencyBoosts} active
                </Typography>
                <Typography variant="caption" color="text.secondary" sx={{ mt: 0.5, display: 'block' }}>
                  Live Units: {metrics.liveAdsEnabled ? 'ON' : 'TEST MODE'} • SSV Boost:{' '}
                  {metrics.rewardedUrgencyBoostEnabled ? 'ON' : 'OFF'}
                </Typography>
                {canViewAds ? (
                  <Button component={Link} href="/ad-config" size="small" sx={{ mt: 0.75, px: 0 }}>
                    Open Ad Control Centre
                  </Button>
                ) : null}
              </CardContent>
            </Card>
          </Box>

          <Box
            sx={{
              display: 'grid',
              gap: 3,
              gridTemplateColumns: { xs: '1fr', lg: 'repeat(2, 1fr)' },
            }}
          >
            <Card>
              <CardContent>
                <Stack direction="row" justifyContent="space-between" alignItems="center" mb={2}>
                  <Box>
                    <Typography variant="h2">Pending Moderation Queue</Typography>
                    <Typography variant="caption" color="text.secondary">
                      Requests awaiting human verification before public listing
                    </Typography>
                  </Box>
                  <Button
                    component={Link}
                    href="/requests"
                    size="small"
                    endIcon={<ArrowForwardIcon fontSize="small" />}
                  >
                    Open queue
                  </Button>
                </Stack>

                <Stack spacing={1.25}>
                  {pendingRequests.length === 0 ? (
                    <Box sx={{ p: 2, borderRadius: 2.5, bgcolor: '#F7FAF6' }}>
                      <Typography variant="body2" color="text.secondary">
                        No pending requests in queue right now.
                      </Typography>
                    </Box>
                  ) : (
                    pendingRequests.map((req) => (
                      <Card
                        key={req.id}
                        variant="outlined"
                        sx={{ bgcolor: '#F7FAF6', borderRadius: 3 }}
                      >
                        <CardActionArea
                          component={Link}
                          href={`/requests?requestId=${encodeURIComponent(req.id)}`}
                          sx={{ p: 1.75 }}
                        >
                          <Stack
                            direction="row"
                            justifyContent="space-between"
                            alignItems="flex-start"
                            spacing={1.5}
                          >
                            <Box sx={{ minWidth: 0 }}>
                              <Typography variant="body2" fontWeight={700} noWrap>
                                {req.institutionName}
                              </Typography>
                              <Typography variant="caption" color="text.secondary">
                                {formatInr(req.outstandingAmount)} • {req.city}, {req.state} •{' '}
                                {req.imageCount} bill image{req.imageCount === 1 ? '' : 's'}
                              </Typography>
                            </Box>
                            <Stack direction="row" spacing={0.75} flexShrink={0}>
                              <UrgencyBadge tier={req.urgencyTier} />
                              <ModerationStatusBadge status={req.moderationStatus} />
                            </Stack>
                          </Stack>
                        </CardActionArea>
                      </Card>
                    ))
                  )}
                </Stack>
              </CardContent>
            </Card>

            <Card>
              <CardContent>
                <Stack direction="row" justifyContent="space-between" alignItems="center" mb={2}>
                  <Box>
                    <Typography variant="h2">Open Safety & Fraud Reports</Typography>
                    <Typography variant="caption" color="text.secondary">
                      Community reports requiring moderator investigation
                    </Typography>
                  </Box>
                  <Button
                    component={Link}
                    href="/reports"
                    size="small"
                    endIcon={<ArrowForwardIcon fontSize="small" />}
                  >
                    View all
                  </Button>
                </Stack>

                <Stack spacing={1.25}>
                  {openReports.length === 0 ? (
                    <Box sx={{ p: 2, borderRadius: 2.5, bgcolor: '#F7FAF6' }}>
                      <Typography variant="body2" color="text.secondary">
                        All safety reports have been resolved or dismissed.
                      </Typography>
                    </Box>
                  ) : (
                    openReports.map((rep) => (
                      <Card
                        key={rep.id}
                        variant="outlined"
                        sx={{ bgcolor: '#F7FAF6', borderRadius: 3 }}
                      >
                        <CardActionArea component={Link} href="/reports" sx={{ p: 1.75 }}>
                          <Stack
                            direction="row"
                            justifyContent="space-between"
                            alignItems="flex-start"
                            spacing={1.5}
                          >
                            <Box sx={{ minWidth: 0 }}>
                              <Typography variant="body2" fontWeight={700}>
                                {getReportCategoryLabel(rep.reportCategory)}
                              </Typography>
                              <Typography variant="caption" color="text.secondary" noWrap>
                                Reported: {rep.reportedName || rep.reportedUserId} •{' '}
                                {formatDateTime(rep.createdAt)}
                              </Typography>
                            </Box>
                            <ReportStatusBadge status={rep.status} />
                          </Stack>
                        </CardActionArea>
                      </Card>
                    ))
                  )}
                </Stack>
              </CardContent>
            </Card>
          </Box>

          <Card>
            <CardContent>
              <Stack direction="row" justifyContent="space-between" alignItems="center" mb={2}>
                <Stack direction="row" spacing={1} alignItems="center">
                  <HistoryEduOutlinedIcon fontSize="small" color="secondary" />
                  <Typography variant="h2">Recent Audit Events</Typography>
                </Stack>
                <Button
                  component={Link}
                  href="/audit-logs"
                  size="small"
                  endIcon={<ArrowForwardIcon fontSize="small" />}
                >
                  Full audit log
                </Button>
              </Stack>

              {recentAudits.length === 0 ? (
                <Box sx={{ p: 2, borderRadius: 2.5, bgcolor: '#F7FAF6' }}>
                  <Typography variant="body2" color="text.secondary">
                    No audit events recorded yet.
                  </Typography>
                </Box>
              ) : (
                <Stack divider={<Divider />}>
                  {recentAudits.map((evt) => (
                    <Stack
                      key={evt.id}
                      direction={{ xs: 'column', sm: 'row' }}
                      justifyContent="space-between"
                      alignItems={{ xs: 'flex-start', sm: 'center' }}
                      spacing={0.5}
                      sx={{ py: 1.25 }}
                    >
                      <Box>
                        <Typography
                          component="span"
                          variant="body2"
                          fontWeight={700}
                          color="secondary.main"
                        >
                          {formatEventLabel(evt.eventType)}
                        </Typography>
                        <Typography
                          component="span"
                          variant="caption"
                          color="text.secondary"
                          sx={{ ml: 1.25 }}
                        >
                          {evt.actorRole} • {evt.targetType}:{evt.targetId.slice(0, 8)}
                        </Typography>
                      </Box>
                      <Typography
                        variant="caption"
                        color="text.secondary"
                        className="tabular-nums"
                      >
                        {formatDateTime(evt.createdAt)}
                      </Typography>
                    </Stack>
                  ))}
                </Stack>
              )}
            </CardContent>
          </Card>
        </>
      ) : null}
    </Stack>
  );
}

function MetricCard({
  label,
  value,
  subtitle,
  Icon,
  color,
  href,
}: {
  label: string;
  value: number;
  subtitle: string;
  Icon: React.ComponentType<{ fontSize?: 'small'; sx?: Record<string, unknown> }>;
  color: string;
  href: string;
}) {
  return (
    <Card>
      <CardActionArea component={Link} href={href} sx={{ height: '100%' }}>
        <CardContent>
          <Stack direction="row" justifyContent="space-between" alignItems="center">
            <Typography variant="caption" fontWeight={700} color="text.secondary">
              {label.toUpperCase()}
            </Typography>
            <Icon fontSize="small" sx={{ color }} />
          </Stack>
          <Typography
            variant="h3"
            fontWeight={700}
            className="tabular-nums"
            sx={{ mt: 1, color }}
          >
            {value}
          </Typography>
          <Typography variant="caption" color="text.secondary" sx={{ mt: 0.75, display: 'block' }}>
            {subtitle}
          </Typography>
        </CardContent>
      </CardActionArea>
    </Card>
  );
}
