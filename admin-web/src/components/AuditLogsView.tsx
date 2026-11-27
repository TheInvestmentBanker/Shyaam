'use client';

import React, { useCallback, useEffect, useMemo, useState } from 'react';
import Alert from '@mui/material/Alert';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Card from '@mui/material/Card';
import CardContent from '@mui/material/CardContent';
import FormControl from '@mui/material/FormControl';
import InputAdornment from '@mui/material/InputAdornment';
import InputLabel from '@mui/material/InputLabel';
import MenuItem from '@mui/material/MenuItem';
import Pagination from '@mui/material/Pagination';
import Select from '@mui/material/Select';
import Stack from '@mui/material/Stack';
import TextField from '@mui/material/TextField';
import Typography from '@mui/material/Typography';
import DownloadIcon from '@mui/icons-material/Download';
import ExpandLessIcon from '@mui/icons-material/ExpandLess';
import ExpandMoreIcon from '@mui/icons-material/ExpandMore';
import Chip from '@mui/material/Chip';
import Collapse from '@mui/material/Collapse';
import LockOutlinedIcon from '@mui/icons-material/LockOutlined';
import RefreshIcon from '@mui/icons-material/Refresh';
import SearchIcon from '@mui/icons-material/Search';
import SettingsOutlinedIcon from '@mui/icons-material/SettingsOutlined';
import { bffFetch, BffApiError } from '@/lib/api-client';
import { formatBytes, formatDateTime, formatEventLabel } from '@/lib/formatters';
import type { AuditEventItem, SystemConfigOverview } from '@/types/admin';
import { EmptyState, ErrorBanner, SkeletonRows } from '@/components/StateViews';
import { Badge } from '@/components/StatusBadge';

export function AuditLogsView() {
  const [events, setEvents] = useState<AuditEventItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [roleFilter, setRoleFilter] = useState('ALL');
  const [targetFilter, setTargetFilter] = useState('ALL');
  const [categoryFilter, setCategoryFilter] = useState<'ALL' | 'MODERATION' | 'ADS' | 'USERS' | 'REPORTS' | 'SECURITY'>('ALL');
  const [searchQuery, setSearchQuery] = useState('');
  const [page, setPage] = useState(1);
  const [expandedIds, setExpandedIds] = useState<Record<string, boolean>>({});
  const [showSystemConfig, setShowSystemConfig] = useState(false);
  const [systemConfig, setSystemConfig] = useState<SystemConfigOverview | null>(null);
  const [configLoading, setConfigLoading] = useState(false);
  const pageSize = 25;

  const loadAuditLogs = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await bffFetch<{ items: AuditEventItem[] }>('/api/admin/audit-logs');
      setEvents(res.items);
    } catch (err) {
      setError(
        err instanceof BffApiError ? err.message : 'Failed to load server audit trail.'
      );
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadAuditLogs();
  }, [loadAuditLogs]);

  const targetTypes = useMemo(() => {
    const set = new Set<string>();
    events.forEach((e) => {
      if (e.targetType) set.add(e.targetType);
    });
    return Array.from(set).sort();
  }, [events]);

  const filteredEvents = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return events.filter((evt) => {
      if (roleFilter !== 'ALL' && evt.actorRole !== roleFilter) return false;
      if (targetFilter !== 'ALL' && evt.targetType !== targetFilter) return false;
      if (categoryFilter === 'MODERATION' && evt.targetType !== 'assistance_request') return false;
      if (categoryFilter === 'ADS' && evt.targetType !== 'remote_config') return false;
      if (categoryFilter === 'USERS' && evt.targetType !== 'user') return false;
      if (categoryFilter === 'REPORTS' && evt.targetType !== 'user_report') return false;
      if (
        categoryFilter === 'SECURITY' &&
        !evt.eventType.includes('TOKEN') &&
        !evt.eventType.includes('PASSWORD') &&
        !evt.eventType.includes('ROLE') &&
        !evt.eventType.includes('CONSENT')
      ) {
        return false;
      }
      if (!q) return true;
      return (
        evt.eventType.toLowerCase().includes(q) ||
        evt.targetType.toLowerCase().includes(q) ||
        evt.targetId.toLowerCase().includes(q) ||
        (evt.actorId || '').toLowerCase().includes(q) ||
        JSON.stringify(evt.metadata || {}).toLowerCase().includes(q)
      );
    });
  }, [events, roleFilter, targetFilter, categoryFilter, searchQuery]);

  const totalPages = Math.max(1, Math.ceil(filteredEvents.length / pageSize));
  const safePage = Math.min(page, totalPages);
  const paginatedEvents = useMemo(() => {
    const start = (safePage - 1) * pageSize;
    return filteredEvents.slice(start, start + pageSize);
  }, [filteredEvents, safePage, pageSize]);

  useEffect(() => {
    setPage(1);
  }, [roleFilter, targetFilter, categoryFilter, searchQuery]);

  async function toggleSystemConfig() {
    const nextOpen = !showSystemConfig;
    setShowSystemConfig(nextOpen);
    if (nextOpen && !systemConfig) {
      setConfigLoading(true);
      try {
        const res = await bffFetch<SystemConfigOverview>('/api/admin/system-config');
        setSystemConfig(res);
      } catch (err) {
        setError(
          err instanceof BffApiError ? err.message : 'Failed to load system configuration.'
        );
      } finally {
        setConfigLoading(false);
      }
    }
  }

  function toggleExpand(id: string) {
    setExpandedIds((prev) => ({ ...prev, [id]: !prev[id] }));
  }

  function exportJson() {
    const blob = new Blob([JSON.stringify(filteredEvents, null, 2)], {
      type: 'application/json',
    });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `shyaam-audit-logs-${new Date().toISOString().slice(0, 10)}.json`;
    link.click();
    URL.revokeObjectURL(url);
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
          <Typography variant="h1">Immutable Audit Logs</Typography>
          <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
            Read-only server record of administrative decisions, security events, and reports
          </Typography>
        </Box>
        <Stack direction="row" spacing={1.25} flexWrap="wrap">
          <Button
            variant="outlined"
            color="inherit"
            startIcon={<SettingsOutlinedIcon fontSize="small" />}
            onClick={() => void toggleSystemConfig()}
            sx={{ bgcolor: 'background.paper', borderColor: '#DCE9DF' }}
          >
            {showSystemConfig ? 'Hide System Config' : 'System Config'}
          </Button>
          <Button
            variant="outlined"
            color="secondary"
            startIcon={<DownloadIcon fontSize="small" />}
            disabled={filteredEvents.length === 0}
            onClick={exportJson}
            sx={{ bgcolor: 'background.paper', borderColor: '#DCE9DF' }}
          >
            Export JSON
          </Button>
          <Button
            variant="outlined"
            color="inherit"
            startIcon={<RefreshIcon fontSize="small" />}
            disabled={loading}
            onClick={() => void loadAuditLogs()}
            sx={{ bgcolor: 'background.paper', borderColor: '#DCE9DF' }}
          >
            Refresh
          </Button>
        </Stack>
      </Stack>

      <Alert
        severity="success"
        variant="outlined"
        icon={<LockOutlinedIcon fontSize="small" />}
        sx={{ bgcolor: '#E5F3E8', borderColor: '#C5E3CE', color: '#285B40', borderRadius: 3 }}
      >
        Append-only compliance ledger: audit events cannot be edited or deleted via API
        (backend returns up to 200 latest entries).
      </Alert>

      {error ? <ErrorBanner message={error} onRetry={() => void loadAuditLogs()} /> : null}

      <Collapse in={showSystemConfig}>
        <Card>
          <CardContent>
            <Typography variant="subtitle2" fontWeight={700} mb={1}>
              Effective Non-Secret Runtime & Feature Flag Configuration
            </Typography>
            {configLoading ? (
              <Typography variant="caption" color="text.secondary">
                Loading non-secret system config...
              </Typography>
            ) : systemConfig ? (
              <Box
                sx={{
                  display: 'grid',
                  gap: 1.25,
                  gridTemplateColumns: { xs: 'repeat(2, 1fr)', sm: 'repeat(4, 1fr)' },
                }}
              >
                <Typography variant="caption">
                  <strong>Env:</strong> {systemConfig.runtime.nodeEnv}
                </Typography>
                <Typography variant="caption">
                  <strong>Uploads:</strong> {systemConfig.runtime.uploadsEnabled ? 'ON' : 'OFF'} (
                  {systemConfig.runtime.storageMode})
                </Typography>
                <Typography variant="caption">
                  <strong>Upload Max:</strong> {formatBytes(systemConfig.runtime.maxUploadBytes)}
                </Typography>
                <Typography variant="caption">
                  <strong>Attachment Quota:</strong> {systemConfig.runtime.maxImagesPerRequest} img +{' '}
                  {systemConfig.runtime.maxPdfsPerRequest} PDF (≤{systemConfig.runtime.maxPdfPages}p)
                </Typography>
                <Typography variant="caption">
                  <strong>Preset:</strong> {systemConfig.runtime.cloudinaryUploadPreset ?? '—'}
                </Typography>
                <Typography variant="caption">
                  <strong>Live Ad Units:</strong>{' '}
                  {systemConfig.adsConfig.liveAdsEnabled ? 'ON' : 'TEST MODE'}
                </Typography>
                <Typography variant="caption">
                  <strong>SSV Boost Flag:</strong>{' '}
                  {systemConfig.adsConfig.rewardedUrgencyBoostEnabled ? 'ON' : 'OFF'}
                </Typography>
                <Typography variant="caption">
                  <strong>Mod Queue Warn:</strong>{' '}
                  {systemConfig.opsThresholds.pendingModerationWarning}
                </Typography>
              </Box>
            ) : null}
          </CardContent>
        </Card>
      </Collapse>

      <Card>
        <CardContent sx={{ pb: '16px !important' }}>
          <Box
            sx={{
              display: 'grid',
              gap: 1.5,
              gridTemplateColumns: { xs: '1fr', sm: 'repeat(3, 1fr)' },
            }}
          >
            <TextField
              size="small"
              type="search"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Search event, target ID, actor, metadata..."
              aria-label="Search audit logs"
              slotProps={{
                input: {
                  startAdornment: (
                    <InputAdornment position="start">
                      <SearchIcon fontSize="small" color="action" />
                    </InputAdornment>
                  ),
                },
              }}
            />
            <FormControl size="small">
              <InputLabel id="audit-role-label">Actor Role</InputLabel>
              <Select
                labelId="audit-role-label"
                label="Actor Role"
                value={roleFilter}
                onChange={(e) => setRoleFilter(e.target.value)}
              >
                <MenuItem value="ALL">All Actor Roles</MenuItem>
                <MenuItem value="SUPER_ADMIN">SUPER_ADMIN</MenuItem>
                <MenuItem value="OPERATIONS">OPERATIONS</MenuItem>
                <MenuItem value="MODERATOR">MODERATOR</MenuItem>
                <MenuItem value="ADMIN">ADMIN</MenuItem>
                <MenuItem value="USER">USER</MenuItem>
                <MenuItem value="SYSTEM">SYSTEM</MenuItem>
              </Select>
            </FormControl>
            <FormControl size="small">
              <InputLabel id="audit-target-label">Target Type</InputLabel>
              <Select
                labelId="audit-target-label"
                label="Target Type"
                value={targetFilter}
                onChange={(e) => setTargetFilter(e.target.value)}
              >
                <MenuItem value="ALL">All Target Types</MenuItem>
                {targetTypes.map((t) => (
                  <MenuItem key={t} value={t}>
                    {t}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
          </Box>
          <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap mt={1.5}>
            {(
              [
                ['ALL', 'All Events'],
                ['MODERATION', 'Moderation'],
                ['ADS', 'Ads & Config'],
                ['USERS', 'Users & RBAC'],
                ['REPORTS', 'Safety Reports'],
                ['SECURITY', 'Auth & Security'],
              ] as const
            ).map(([catKey, catLabel]) => (
              <Chip
                key={catKey}
                size="small"
                label={catLabel}
                color={categoryFilter === catKey ? 'primary' : 'default'}
                variant={categoryFilter === catKey ? 'filled' : 'outlined'}
                onClick={() => setCategoryFilter(catKey)}
              />
            ))}
          </Stack>
        </CardContent>
      </Card>

      {loading && events.length === 0 ? (
        <SkeletonRows rows={6} />
      ) : filteredEvents.length === 0 ? (
        <EmptyState
          title="No audit events match"
          description="Try clearing search filters or refreshing the audit ledger."
        />
      ) : (
        <Stack spacing={1.25}>
          <Typography variant="caption" fontWeight={700} color="text.secondary">
            SHOWING {paginatedEvents.length} OF {filteredEvents.length} EVENT
            {filteredEvents.length === 1 ? '' : 'S'}
            {events.length >= 200 ? ' (backend cap: latest 200)' : ''}
          </Typography>
          {paginatedEvents.map((evt) => {
            const hasMeta = evt.metadata && Object.keys(evt.metadata).length > 0;
            const expanded = Boolean(expandedIds[evt.id]);
            return (
              <Card key={evt.id}>
                <CardContent sx={{ p: 2 }}>
                  <Stack
                    direction={{ xs: 'column', sm: 'row' }}
                    justifyContent="space-between"
                    alignItems={{ xs: 'flex-start', sm: 'center' }}
                    spacing={1.5}
                  >
                    <Box>
                      <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
                        <Typography variant="body2" fontWeight={700} color="secondary.main">
                          {formatEventLabel(evt.eventType)}
                        </Typography>
                        <Badge tone={evt.actorRole === 'ADMIN' ? 'mint' : 'neutral'}>
                          {evt.actorRole}
                        </Badge>
                        <Typography variant="caption" className="font-mono" color="text.secondary">
                          {evt.eventType}
                        </Typography>
                      </Stack>
                      <Typography variant="caption" color="text.secondary" sx={{ mt: 0.5, display: 'block' }}>
                        Target: <code className="font-mono">{evt.targetType}:{evt.targetId}</code>
                        {evt.actorId ? <> • Actor: <code className="font-mono">{evt.actorId}</code></> : null}
                      </Typography>
                    </Box>
                    <Stack direction="row" spacing={1.5} alignItems="center">
                      <Typography variant="caption" color="text.secondary" className="tabular-nums">
                        {formatDateTime(evt.createdAt)}
                      </Typography>
                      {hasMeta ? (
                        <Button
                          size="small"
                          variant="outlined"
                          color="inherit"
                          endIcon={expanded ? <ExpandLessIcon fontSize="small" /> : <ExpandMoreIcon fontSize="small" />}
                          onClick={() => toggleExpand(evt.id)}
                          sx={{ borderColor: '#DCE9DF', bgcolor: '#F7FAF6' }}
                        >
                          Metadata
                        </Button>
                      ) : null}
                    </Stack>
                  </Stack>
                  {expanded && hasMeta ? (
                    <Box
                      component="pre"
                      className="font-mono"
                      sx={{
                        mt: 1.5,
                        mb: 0,
                        p: 1.5,
                        borderRadius: 2,
                        border: '1px solid #DCE9DF',
                        bgcolor: '#F7FAF6',
                        fontSize: '0.75rem',
                        overflowX: 'auto',
                      }}
                    >
                      {JSON.stringify(evt.metadata, null, 2)}
                    </Box>
                  ) : null}
                </CardContent>
              </Card>
            );
          })}
          {totalPages > 1 ? (
            <Stack alignItems="center" sx={{ pt: 1 }}>
              <Pagination
                count={totalPages}
                page={safePage}
                onChange={(_e, next) => setPage(next)}
                color="primary"
                shape="rounded"
              />
            </Stack>
          ) : null}
        </Stack>
      )}
    </Stack>
  );
}
