'use client';

import React, { useCallback, useEffect, useMemo, useState } from 'react';
import Link from 'next/link';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Card from '@mui/material/Card';
import CardContent from '@mui/material/CardContent';
import FormControl from '@mui/material/FormControl';
import InputAdornment from '@mui/material/InputAdornment';
import InputLabel from '@mui/material/InputLabel';
import MenuItem from '@mui/material/MenuItem';
import MuiLink from '@mui/material/Link';
import Select from '@mui/material/Select';
import Stack from '@mui/material/Stack';
import Tab from '@mui/material/Tab';
import Tabs from '@mui/material/Tabs';
import TextField from '@mui/material/TextField';
import Typography from '@mui/material/Typography';
import CancelOutlinedIcon from '@mui/icons-material/CancelOutlined';
import CheckCircleOutlineIcon from '@mui/icons-material/CheckCircleOutline';
import FlagOutlinedIcon from '@mui/icons-material/FlagOutlined';
import OpenInNewIcon from '@mui/icons-material/OpenInNew';
import PolicyOutlinedIcon from '@mui/icons-material/PolicyOutlined';
import RefreshIcon from '@mui/icons-material/Refresh';
import SearchIcon from '@mui/icons-material/Search';
import { bffFetch, BffApiError } from '@/lib/api-client';
import { hasAdminPermission } from '@/lib/rbac';
import {
  REPORT_CATEGORY_LABELS,
  formatDateTime,
  getReportCategoryLabel,
} from '@/lib/formatters';
import type { AdminRole, ReportStatus, SafetyReportItem } from '@/types/admin';
import {
  ConfirmDialog,
  EmptyState,
  ErrorBanner,
  SkeletonRows,
  SuccessBanner,
} from '@/components/StateViews';
import { ReportStatusBadge } from '@/components/StatusBadge';

type StatusFilter = 'ALL' | ReportStatus;

const STATUS_TABS: Array<{ value: StatusFilter; label: string }> = [
  { value: 'ALL', label: 'All Reports' },
  { value: 'PENDING_REVIEW', label: 'Pending Review' },
  { value: 'INVESTIGATING', label: 'Investigating' },
  { value: 'RESOLVED', label: 'Resolved' },
  { value: 'DISMISSED', label: 'Dismissed' },
];

export function ReportsView({ adminRole = 'SUPER_ADMIN' }: { adminRole?: AdminRole }) {
  const canManageReports = hasAdminPermission(adminRole, 'manage_reports');
  const [reports, setReports] = useState<SafetyReportItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);

  const [statusFilter, setStatusFilter] = useState<StatusFilter>('ALL');
  const [categoryFilter, setCategoryFilter] = useState('ALL');
  const [searchQuery, setSearchQuery] = useState('');

  const [pendingAction, setPendingAction] = useState<{
    report: SafetyReportItem;
    nextStatus: 'INVESTIGATING' | 'RESOLVED' | 'DISMISSED';
  } | null>(null);
  const [updating, setUpdating] = useState(false);

  const loadReports = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await bffFetch<{ items: SafetyReportItem[] }>('/api/admin/reports');
      setReports(res.items);
    } catch (err) {
      setError(
        err instanceof BffApiError ? err.message : 'Failed to load safety reports.'
      );
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadReports();
  }, [loadReports]);

  const filteredReports = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return reports.filter((rep) => {
      if (statusFilter !== 'ALL' && rep.status !== statusFilter) return false;
      if (categoryFilter !== 'ALL' && rep.reportCategory !== categoryFilter) return false;
      if (!q) return true;
      return (
        rep.reporterName.toLowerCase().includes(q) ||
        rep.reportedName.toLowerCase().includes(q) ||
        rep.description.toLowerCase().includes(q) ||
        rep.reportedUserId.toLowerCase().includes(q) ||
        rep.id.toLowerCase().includes(q)
      );
    });
  }, [reports, statusFilter, categoryFilter, searchQuery]);

  async function applyStatusUpdate(
    report: SafetyReportItem,
    nextStatus: 'INVESTIGATING' | 'RESOLVED' | 'DISMISSED'
  ) {
    setUpdating(true);
    setError(null);
    setFeedback(null);
    try {
      await bffFetch(`/api/admin/reports/${encodeURIComponent(report.id)}/status`, {
        method: 'POST',
        body: { status: nextStatus },
      });
      setReports((prev) =>
        prev.map((item) =>
          item.id === report.id ? { ...item, status: nextStatus } : item
        )
      );
      setFeedback(`Report updated to ${nextStatus}.`);
      setPendingAction(null);
    } catch (err) {
      setError(
        err instanceof BffApiError ? err.message : 'Failed to update report status.'
      );
    } finally {
      setUpdating(false);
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
          <Typography variant="h1">Safety & Fraud Reports</Typography>
          <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
            Investigate abuse, advance-fee fraud, forged bills, or harassment reports
          </Typography>
        </Box>
        <Button
          variant="outlined"
          color="inherit"
          startIcon={<RefreshIcon />}
          disabled={loading}
          onClick={() => void loadReports()}
          sx={{ borderColor: '#DCE9DF', bgcolor: 'background.paper' }}
        >
          Refresh Reports
        </Button>
      </Stack>

      {feedback ? (
        <SuccessBanner message={feedback} onDismiss={() => setFeedback(null)} />
      ) : null}
      {error ? <ErrorBanner message={error} onRetry={() => void loadReports()} /> : null}

      <Card>
        <CardContent sx={{ pb: '16px !important' }}>
          <Tabs
            value={statusFilter}
            onChange={(_e, next) => setStatusFilter(next as StatusFilter)}
            variant="scrollable"
            scrollButtons="auto"
            sx={{ borderBottom: '1px solid #DCE9DF', mb: 2 }}
          >
            {STATUS_TABS.map((tab) => (
              <Tab key={tab.value} value={tab.value} label={tab.label} />
            ))}
          </Tabs>

          <Box
            sx={{
              display: 'grid',
              gap: 1.5,
              gridTemplateColumns: { xs: '1fr', sm: 'repeat(2, 1fr)' },
            }}
          >
            <TextField
              size="small"
              type="search"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Search reporter, reported user, description..."
              aria-label="Search safety reports"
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
              <InputLabel id="report-category-filter-label">Report Category</InputLabel>
              <Select
                labelId="report-category-filter-label"
                label="Report Category"
                value={categoryFilter}
                onChange={(e) => setCategoryFilter(e.target.value)}
              >
                <MenuItem value="ALL">All Categories</MenuItem>
                {Object.entries(REPORT_CATEGORY_LABELS).map(([key, label]) => (
                  <MenuItem key={key} value={key}>
                    {label}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
          </Box>
        </CardContent>
      </Card>

      {loading && reports.length === 0 ? (
        <SkeletonRows rows={4} />
      ) : filteredReports.length === 0 ? (
        <EmptyState
          title="No safety reports found"
          description="No community safety reports match your selected filters."
        />
      ) : (
        <Stack spacing={1.5}>
          <Typography variant="caption" fontWeight={700} color="text.secondary">
            SHOWING {filteredReports.length} REPORT{filteredReports.length === 1 ? '' : 'S'}
            {reports.length >= 150 ? ' (backend cap: latest 150)' : ''}
          </Typography>
          {filteredReports.map((rep) => {
            const isOpen =
              rep.status === 'PENDING_REVIEW' || rep.status === 'INVESTIGATING';
            return (
              <Card key={rep.id}>
                <CardContent sx={{ p: 2.5 }}>
                  <Stack
                    direction="row"
                    justifyContent="space-between"
                    alignItems="flex-start"
                    spacing={2}
                  >
                    <Stack direction="row" spacing={1.5} alignItems="center">
                      <Box
                        sx={{
                          width: 38,
                          height: 38,
                          borderRadius: 2.5,
                          bgcolor: '#FCEBEB',
                          color: '#C65353',
                          display: 'flex',
                          alignItems: 'center',
                          justifyContent: 'center',
                        }}
                      >
                        <FlagOutlinedIcon fontSize="small" />
                      </Box>
                      <Box>
                        <Typography variant="subtitle1" fontWeight={700}>
                          {getReportCategoryLabel(rep.reportCategory)}
                        </Typography>
                        <Typography variant="caption" color="text.secondary">
                          Filed {formatDateTime(rep.createdAt)} • Report{' '}
                          <code className="font-mono">{rep.id.slice(0, 8)}</code>
                        </Typography>
                      </Box>
                    </Stack>
                    <ReportStatusBadge status={rep.status} />
                  </Stack>

                  <Box
                    sx={{
                      mt: 2,
                      p: 1.75,
                      borderRadius: 2.5,
                      bgcolor: '#F7FAF6',
                      display: 'grid',
                      gap: 1.5,
                      gridTemplateColumns: { xs: '1fr', sm: 'repeat(3, 1fr)' },
                    }}
                  >
                    <Typography variant="caption">
                      <strong>Reporter:</strong>{' '}
                      {rep.reporterName || rep.reporterId.slice(0, 8)}
                    </Typography>
                    <Typography variant="caption">
                      <strong>Reported Account:</strong>{' '}
                      <MuiLink
                        component={Link}
                        href={`/users?search=${encodeURIComponent(rep.reportedUserId)}`}
                        underline="hover"
                        sx={{ fontWeight: 700, inlineSize: 'fit-content' }}
                      >
                        {rep.reportedName || rep.reportedUserId.slice(0, 8)}{' '}
                        <OpenInNewIcon sx={{ fontSize: 12, verticalAlign: 'middle' }} />
                      </MuiLink>
                    </Typography>
                    <Typography variant="caption">
                      <strong>Linked Request:</strong>{' '}
                      {rep.assistanceRequestId ? (
                        <MuiLink
                          component={Link}
                          href={`/requests?requestId=${encodeURIComponent(rep.assistanceRequestId)}`}
                          underline="hover"
                          sx={{ fontWeight: 700 }}
                        >
                          #{rep.assistanceRequestId.slice(0, 8)}{' '}
                          <OpenInNewIcon sx={{ fontSize: 12, verticalAlign: 'middle' }} />
                        </MuiLink>
                      ) : (
                        'None'
                      )}
                    </Typography>
                  </Box>

                  <Typography variant="body2" sx={{ mt: 2, lineHeight: 1.6 }}>
                    {rep.description}
                  </Typography>

                  {isOpen && canManageReports ? (
                    <Stack
                      direction="row"
                      spacing={1.25}
                      flexWrap="wrap"
                      useFlexGap
                      sx={{ mt: 2, pt: 2, borderTop: '1px solid #DCE9DF' }}
                    >
                      {rep.status === 'PENDING_REVIEW' ? (
                        <Button
                          size="small"
                          variant="outlined"
                          color="warning"
                          startIcon={<PolicyOutlinedIcon fontSize="small" />}
                          disabled={updating}
                          onClick={() => void applyStatusUpdate(rep, 'INVESTIGATING')}
                        >
                          Mark Investigating
                        </Button>
                      ) : null}

                      <Button
                        size="small"
                        variant="contained"
                        color="primary"
                        startIcon={<CheckCircleOutlineIcon fontSize="small" />}
                        disabled={updating}
                        onClick={() =>
                          setPendingAction({ report: rep, nextStatus: 'RESOLVED' })
                        }
                      >
                        Resolve Report
                      </Button>

                      <Button
                        size="small"
                        variant="outlined"
                        color="error"
                        startIcon={<CancelOutlinedIcon fontSize="small" />}
                        disabled={updating}
                        onClick={() =>
                          setPendingAction({ report: rep, nextStatus: 'DISMISSED' })
                        }
                      >
                        Dismiss
                      </Button>
                    </Stack>
                  ) : null}
                </CardContent>
              </Card>
            );
          })}
        </Stack>
      )}

      <ConfirmDialog
        open={pendingAction !== null}
        title={
          pendingAction?.nextStatus === 'RESOLVED'
            ? 'Mark safety report as resolved?'
            : 'Dismiss safety report?'
        }
        description={
          pendingAction?.nextStatus === 'RESOLVED'
            ? `Confirm that appropriate moderation or account action has been taken regarding ${pendingAction.report.reportedName || 'the reported user'}. This status update is permanently audit-logged.`
            : 'Dismissing marks this report closed without further investigation. This action is permanently audit-logged.'
        }
        confirmLabel={
          pendingAction?.nextStatus === 'RESOLVED' ? 'Confirm Resolve' : 'Confirm Dismiss'
        }
        tone={pendingAction?.nextStatus === 'DISMISSED' ? 'danger' : 'primary'}
        busy={updating}
        onCancel={() => setPendingAction(null)}
        onConfirm={() => {
          if (pendingAction) {
            void applyStatusUpdate(pendingAction.report, pendingAction.nextStatus);
          }
        }}
      />
    </Stack>
  );
}
