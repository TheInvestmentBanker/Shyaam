'use client';

import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Card from '@mui/material/Card';
import CardActionArea from '@mui/material/CardActionArea';
import CardContent from '@mui/material/CardContent';
import Divider from '@mui/material/Divider';
import FormControl from '@mui/material/FormControl';
import InputAdornment from '@mui/material/InputAdornment';
import InputLabel from '@mui/material/InputLabel';
import MenuItem from '@mui/material/MenuItem';
import Select from '@mui/material/Select';
import Stack from '@mui/material/Stack';
import Tab from '@mui/material/Tab';
import Tabs from '@mui/material/Tabs';
import TextField from '@mui/material/TextField';
import Typography from '@mui/material/Typography';
import CancelOutlinedIcon from '@mui/icons-material/CancelOutlined';
import CheckIcon from '@mui/icons-material/Check';
import EditNoteIcon from '@mui/icons-material/EditNote';
import HistoryIcon from '@mui/icons-material/History';
import RefreshIcon from '@mui/icons-material/Refresh';
import RestoreIcon from '@mui/icons-material/Restore';
import SearchIcon from '@mui/icons-material/Search';
import Alert from '@mui/material/Alert';
import { bffFetch, BffApiError } from '@/lib/api-client';
import { hasAdminPermission } from '@/lib/rbac';
import {
  CATEGORY_LABELS,
  MODERATION_STATUS_LABELS,
  formatDate,
  formatDateTime,
  formatInr,
} from '@/lib/formatters';
import type {
  AdminRole,
  AssistanceRequestItem,
  ModerationDecisionRecord,
  ModerationStatus,
  RequestCategory,
  UrgencyTier,
} from '@/types/admin';
import { BillAttachmentViewer } from '@/components/BillAttachmentViewer';
import {
  ConfirmDialog,
  EmptyState,
  ErrorBanner,
  SkeletonRows,
  SuccessBanner,
} from '@/components/StateViews';
import {
  CategoryBadge,
  ModerationStatusBadge,
  UrgencyBadge,
} from '@/components/StatusBadge';

type StatusFilter = 'ALL' | ModerationStatus;

const STATUS_TABS: Array<{ value: StatusFilter; label: string }> = [
  { value: 'ALL', label: 'All' },
  { value: 'PENDING_REVIEW', label: 'Pending Review' },
  { value: 'NEEDS_CHANGES', label: 'Needs Changes' },
  { value: 'APPROVED', label: 'Approved' },
  { value: 'REJECTED', label: 'Rejected' },
];

export function RequestsModerationView({
  initialStatusFilter = 'ALL',
  initialRequestId,
  adminRole = 'SUPER_ADMIN',
}: {
  initialStatusFilter?: StatusFilter;
  initialRequestId?: string;
  adminRole?: AdminRole;
}) {
  const canModerate = hasAdminPermission(adminRole, 'moderate_requests');
  const canInspectDocuments = hasAdminPermission(adminRole, 'inspect_bill_documents');
  const [statusFilter, setStatusFilter] = useState<StatusFilter>(initialStatusFilter);
  const [categoryFilter, setCategoryFilter] = useState<'ALL' | RequestCategory>('ALL');
  const [urgencyFilter, setUrgencyFilter] = useState<'ALL' | UrgencyTier>('ALL');
  const [searchQuery, setSearchQuery] = useState('');

  const [requests, setRequests] = useState<AssistanceRequestItem[]>([]);
  const [selectedId, setSelectedId] = useState<string | null>(initialRequestId ?? null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);

  const [noteInput, setNoteInput] = useState('');
  const [moderating, setModerating] = useState(false);
  const [moderationError, setModerationError] = useState<string | null>(null);
  const [pendingDecision, setPendingDecision] = useState<{
    request: AssistanceRequestItem;
    decision: ModerationStatus;
    effectiveNote: string;
  } | null>(null);

  const [history, setHistory] = useState<ModerationDecisionRecord[]>([]);
  const [historyLoading, setHistoryLoading] = useState(false);
  const [historyError, setHistoryError] = useState<string | null>(null);

  const queueAbortRef = useRef<AbortController | null>(null);

  const loadRequests = useCallback(async () => {
    queueAbortRef.current?.abort();
    const controller = new AbortController();
    queueAbortRef.current = controller;

    setLoading(true);
    setError(null);
    try {
      const qs =
        statusFilter !== 'ALL'
          ? `?moderationStatus=${encodeURIComponent(statusFilter)}`
          : '';
      const data = await bffFetch<{ items: AssistanceRequestItem[] }>(
        `/api/admin/requests${qs}`,
        { signal: controller.signal }
      );
      setRequests(data.items);
      setSelectedId((prev) => {
        if (prev && data.items.some((r) => r.id === prev)) return prev;
        return data.items[0]?.id ?? null;
      });
    } catch (err) {
      if (err instanceof Error && err.name === 'AbortError') return;
      setError(
        err instanceof BffApiError
          ? err.message
          : 'Failed to load assistance request queue.'
      );
    } finally {
      if (queueAbortRef.current === controller) {
        setLoading(false);
      }
    }
  }, [statusFilter]);

  useEffect(() => {
    void loadRequests();
    return () => {
      queueAbortRef.current?.abort();
    };
  }, [loadRequests]);

  const filteredRequests = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return requests.filter((req) => {
      if (categoryFilter !== 'ALL' && req.category !== categoryFilter) return false;
      if (urgencyFilter !== 'ALL' && req.urgencyTier !== urgencyFilter) return false;
      if (!q) return true;
      return (
        req.institutionName.toLowerCase().includes(q) ||
        req.billReference.toLowerCase().includes(q) ||
        req.city.toLowerCase().includes(q) ||
        req.state.toLowerCase().includes(q) ||
        req.beneficiaryPublicLabel.toLowerCase().includes(q) ||
        req.id.toLowerCase().includes(q)
      );
    });
  }, [requests, categoryFilter, urgencyFilter, searchQuery]);

  // Keep detail selection strictly consistent with the active filtered list
  const selectedRequest = useMemo(() => {
    if (filteredRequests.length === 0) return null;
    if (!selectedId) return filteredRequests[0];
    return filteredRequests.find((r) => r.id === selectedId) ?? filteredRequests[0];
  }, [filteredRequests, selectedId]);

  const loadHistory = useCallback(async (requestId: string) => {
    setHistoryLoading(true);
    setHistoryError(null);
    try {
      const res = await bffFetch<{ items: ModerationDecisionRecord[] }>(
        `/api/admin/requests/${encodeURIComponent(requestId)}/moderation-history`
      );
      setHistory(res.items);
    } catch (err) {
      setHistoryError(
        err instanceof BffApiError ? err.message : 'Unable to load moderation history.'
      );
    } finally {
      setHistoryLoading(false);
    }
  }, []);

  useEffect(() => {
    if (!selectedRequest) {
      setHistory([]);
      return;
    }
    setModerationError(null);
    setPendingDecision(null);
    setNoteInput(selectedRequest.moderationNote ?? '');
    void loadHistory(selectedRequest.id);
  }, [selectedRequest?.id, loadHistory]); // eslint-disable-line react-hooks/exhaustive-deps

  function requestModerationConfirmation(decision: ModerationStatus) {
    if (!selectedRequest) return;
    setModerationError(null);
    setFeedback(null);

    const trimmedNote = noteInput.trim();
    if ((decision === 'NEEDS_CHANGES' || decision === 'REJECTED') && trimmedNote.length < 5) {
      setModerationError(
        'Please enter a clear moderator note (at least 5 characters) explaining why changes or rejection are required.'
      );
      return;
    }

    const effectiveNote =
      decision === 'APPROVED' && !trimmedNote
        ? 'Approved after bill review.'
        : trimmedNote;

    setPendingDecision({
      request: selectedRequest,
      decision,
      effectiveNote,
    });
  }

  async function confirmModerationSubmission() {
    if (!pendingDecision) return;
    const { request, decision, effectiveNote } = pendingDecision;

    setModerating(true);
    setModerationError(null);
    try {
      await bffFetch(`/api/admin/requests/${encodeURIComponent(request.id)}/moderate`, {
        method: 'POST',
        body: {
          decision,
          ...(effectiveNote ? { note: effectiveNote } : {}),
        },
      });

      setPendingDecision(null);
      setFeedback(
        `Updated "${request.institutionName}" to ${MODERATION_STATUS_LABELS[decision]}.`
      );
      await Promise.all([loadRequests(), loadHistory(request.id)]);
    } catch (err) {
      setPendingDecision(null);
      setModerationError(
        err instanceof BffApiError ? err.message : 'Failed to submit moderation decision.'
      );
    } finally {
      setModerating(false);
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
          <Typography variant="h1">Request Review & Moderation</Typography>
          <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
            Verify institutional bills and private attachments before public discovery
          </Typography>
        </Box>
        <Button
          variant="outlined"
          color="inherit"
          startIcon={<RefreshIcon />}
          disabled={loading}
          onClick={() => void loadRequests()}
          sx={{ borderColor: '#DCE9DF', bgcolor: 'background.paper' }}
        >
          Refresh Queue
        </Button>
      </Stack>

      {feedback ? (
        <SuccessBanner message={feedback} onDismiss={() => setFeedback(null)} />
      ) : null}
      {error ? <ErrorBanner message={error} onRetry={() => void loadRequests()} /> : null}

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
              gridTemplateColumns: { xs: '1fr', sm: 'repeat(3, 1fr)' },
            }}
          >
            <TextField
              size="small"
              type="search"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Search institution, ref, city, beneficiary..."
              aria-label="Search requests"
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
              <InputLabel id="category-filter-label">Category</InputLabel>
              <Select
                labelId="category-filter-label"
                label="Category"
                value={categoryFilter}
                onChange={(e) =>
                  setCategoryFilter(e.target.value as 'ALL' | RequestCategory)
                }
              >
                <MenuItem value="ALL">All Categories</MenuItem>
                {Object.entries(CATEGORY_LABELS).map(([key, label]) => (
                  <MenuItem key={key} value={key}>
                    {label}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>

            <FormControl size="small">
              <InputLabel id="urgency-filter-label">Urgency Tier</InputLabel>
              <Select
                labelId="urgency-filter-label"
                label="Urgency Tier"
                value={urgencyFilter}
                onChange={(e) => setUrgencyFilter(e.target.value as 'ALL' | UrgencyTier)}
              >
                <MenuItem value="ALL">All Urgency Tiers</MenuItem>
                <MenuItem value="CRITICAL">Critical</MenuItem>
                <MenuItem value="URGENT">Urgent</MenuItem>
                <MenuItem value="UPCOMING">Upcoming</MenuItem>
                <MenuItem value="NORMAL">Normal</MenuItem>
              </Select>
            </FormControl>
          </Box>
        </CardContent>
      </Card>

      {loading && requests.length === 0 ? (
        <SkeletonRows rows={5} />
      ) : filteredRequests.length === 0 ? (
        <EmptyState
          title="No matching assistance requests"
          description="Try clearing search filters or selecting another moderation status tab."
        />
      ) : (
        <Box
          sx={{
            display: 'grid',
            gap: 3,
            gridTemplateColumns: { xs: '1fr', lg: '5fr 7fr' },
            alignItems: 'start',
          }}
        >
          {/* Queue List */}
          <Stack spacing={1.25}>
            <Typography variant="caption" fontWeight={700} color="text.secondary">
              SHOWING {filteredRequests.length} REQUEST{filteredRequests.length === 1 ? '' : 'S'}
              {requests.length >= 200 ? ' (backend cap: latest 200)' : ''}
            </Typography>
            <Stack spacing={1.25} sx={{ maxHeight: '75vh', overflowY: 'auto', pr: 0.5 }}>
              {filteredRequests.map((req) => {
                const isSelected = selectedRequest?.id === req.id;
                return (
                  <Card
                    key={req.id}
                    sx={{
                      borderColor: isSelected ? '#267A49' : '#DCE9DF',
                      bgcolor: isSelected ? 'rgba(229, 243, 232, 0.45)' : 'background.paper',
                    }}
                  >
                    <CardActionArea onClick={() => setSelectedId(req.id)} sx={{ p: 2 }}>
                      <Stack direction="row" justifyContent="space-between" spacing={1.5}>
                        <Box sx={{ minWidth: 0 }}>
                          <Typography variant="body2" fontWeight={700} noWrap>
                            {req.institutionName}
                          </Typography>
                          <Typography variant="caption" color="text.secondary" display="block">
                            Ref: <code className="font-mono">{req.billReference}</code> •{' '}
                            {req.city}, {req.state}
                          </Typography>
                        </Box>
                        <ModerationStatusBadge status={req.moderationStatus} />
                      </Stack>

                      <Stack
                        direction="row"
                        justifyContent="space-between"
                        alignItems="center"
                        sx={{ mt: 1.5 }}
                      >
                        <Stack direction="row" spacing={0.75}>
                          <CategoryBadge category={req.category} />
                          <UrgencyBadge tier={req.urgencyTier} />
                        </Stack>
                        <Typography
                          variant="body2"
                          fontWeight={700}
                          color="secondary.main"
                          className="tabular-nums"
                        >
                          {formatInr(req.outstandingAmount)}
                        </Typography>
                      </Stack>

                      <Stack
                        direction="row"
                        justifyContent="space-between"
                        sx={{ mt: 1 }}
                      >
                        <Typography variant="caption" color="text.secondary">
                          {req.imageCount} bill image{req.imageCount === 1 ? '' : 's'} • Due{' '}
                          {formatDate(req.dueDate)}
                        </Typography>
                        <Typography variant="caption" color="text.secondary">
                          By {req.beneficiaryPublicLabel}
                        </Typography>
                      </Stack>
                    </CardActionArea>
                  </Card>
                );
              })}
            </Stack>
          </Stack>

          {/* Inspector Panel */}
          <Box>
            {selectedRequest ? (
              <Card>
                <CardContent sx={{ p: { xs: 2.5, sm: 3 } }}>
                  <Stack spacing={2.5}>
                    <Stack
                      direction={{ xs: 'column', sm: 'row' }}
                      justifyContent="space-between"
                      spacing={2}
                      sx={{ pb: 2, borderBottom: '1px solid #DCE9DF' }}
                    >
                      <Box>
                        <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
                          <Typography variant="h2">{selectedRequest.institutionName}</Typography>
                          <ModerationStatusBadge status={selectedRequest.moderationStatus} />
                        </Stack>
                        <Typography variant="caption" color="text.secondary" sx={{ mt: 0.5, display: 'block' }}>
                          Request ID: <code className="font-mono">{selectedRequest.id}</code> •
                          Beneficiary: {selectedRequest.beneficiaryPublicLabel}
                        </Typography>
                      </Box>
                      <Box sx={{ textAlign: { xs: 'left', sm: 'right' } }}>
                        <Typography variant="caption" color="text.secondary">
                          Outstanding Amount
                        </Typography>
                        <Typography
                          variant="h5"
                          fontWeight={700}
                          color="secondary.main"
                          className="tabular-nums"
                        >
                          {formatInr(selectedRequest.outstandingAmount)}
                        </Typography>
                      </Box>
                    </Stack>

                    <Box
                      sx={{
                        display: 'grid',
                        gap: 1.5,
                        gridTemplateColumns: { xs: 'repeat(2, 1fr)', sm: 'repeat(3, 1fr)' },
                        bgcolor: '#F7FAF6',
                        borderRadius: 3,
                        p: 2,
                      }}
                    >
                      <MetaCell label="Bill Reference" value={selectedRequest.billReference} mono />
                      <MetaCell label="Total Bill" value={formatInr(selectedRequest.billAmount)} />
                      <MetaCell label="Due Date" value={formatDate(selectedRequest.dueDate)} />
                      <MetaCell
                        label="Location"
                        value={`${selectedRequest.city}, ${selectedRequest.state}`}
                      />
                      <MetaCell
                        label="Verification / Status"
                        value={`${selectedRequest.verificationStatus} / ${selectedRequest.assistanceStatus}`}
                        mono
                      />
                      <MetaCell
                        label="Submitted"
                        value={formatDateTime(selectedRequest.createdAt)}
                      />
                      <MetaCell
                        label="Display Preference"
                        value={selectedRequest.publicVisibility}
                        mono
                      />
                      <MetaCell
                        label="Category"
                        value={CATEGORY_LABELS[selectedRequest.category] ?? selectedRequest.category}
                      />
                      <MetaCell label="Urgency Tier" value={selectedRequest.urgencyTier} mono />
                      <MetaCell
                        label="Helper Bill Access"
                        value={
                          selectedRequest.helperBillVisibility
                            ? 'Authorized after approval'
                            : 'Private to moderators'
                        }
                      />
                    </Box>

                    <Box>
                      <Typography variant="caption" fontWeight={700} color="text.secondary">
                        BENEFICIARY STATEMENT
                      </Typography>
                      <Box
                        sx={{
                          mt: 1,
                          p: 2,
                          borderRadius: 2.5,
                          border: '1px solid #DCE9DF',
                          bgcolor: 'background.paper',
                        }}
                      >
                        <Typography variant="body2" sx={{ lineHeight: 1.6 }}>
                          {selectedRequest.description}
                        </Typography>
                      </Box>
                    </Box>

                    {/* Private Bill Image & PDF Inspector */}
                    <BillAttachmentViewer
                      request={selectedRequest}
                      canInspectDocuments={canInspectDocuments}
                    />

                    {/* Moderation Decision Box */}
                    {canModerate ? (
                      <Box
                        sx={{
                          p: 2,
                          borderRadius: 3,
                          border: '1px solid #DCE9DF',
                          bgcolor: 'background.paper',
                        }}
                      >
                      <TextField
                        id="moderator-note"
                        label="Moderator Note (recorded in audit log & shown to beneficiary)"
                        placeholder="e.g. Bill due date and institutional reference verified, or specify what needs clarification..."
                        multiline
                        minRows={2}
                        fullWidth
                        value={noteInput}
                        onChange={(e) => setNoteInput(e.target.value)}
                        slotProps={{ htmlInput: { maxLength: 500 } }}
                      />

                      {moderationError ? (
                        <Box sx={{ mt: 1.5 }}>
                          <ErrorBanner message={moderationError} />
                        </Box>
                      ) : null}

                      <Stack direction="row" spacing={1.25} flexWrap="wrap" useFlexGap sx={{ mt: 2 }}>
                        {selectedRequest.moderationStatus !== 'APPROVED' ? (
                          <Button
                            variant="contained"
                            color="primary"
                            startIcon={<CheckIcon fontSize="small" />}
                            disabled={moderating}
                            onClick={() => requestModerationConfirmation('APPROVED')}
                          >
                            Approve & Publish
                          </Button>
                        ) : null}

                        <Button
                          variant="outlined"
                          color="info"
                          startIcon={<EditNoteIcon fontSize="small" />}
                          disabled={moderating}
                          onClick={() => requestModerationConfirmation('NEEDS_CHANGES')}
                        >
                          Request Changes
                        </Button>

                        {selectedRequest.moderationStatus !== 'REJECTED' ? (
                          <Button
                            variant="outlined"
                            color="error"
                            startIcon={<CancelOutlinedIcon fontSize="small" />}
                            disabled={moderating}
                            onClick={() => requestModerationConfirmation('REJECTED')}
                          >
                            Reject
                          </Button>
                        ) : null}

                        {selectedRequest.moderationStatus !== 'PENDING_REVIEW' ? (
                          <Button
                            variant="outlined"
                            color="inherit"
                            startIcon={<RestoreIcon fontSize="small" />}
                            disabled={moderating}
                            onClick={() => requestModerationConfirmation('PENDING_REVIEW')}
                          >
                            Return to Pending
                          </Button>
                        ) : null}
                      </Stack>
                      </Box>
                    ) : (
                      <Alert severity="info" variant="outlined">
                        Read-only role: moderation decisions require Moderator, Operations, or Super
                        Admin access.
                      </Alert>
                    )}

                    <Divider />

                    {/* Moderation History */}
                    <Box>
                      <Stack direction="row" spacing={1} alignItems="center" mb={1.5}>
                        <HistoryIcon fontSize="small" color="secondary" />
                        <Typography variant="subtitle2" fontWeight={700}>
                          Moderation Decision History
                        </Typography>
                      </Stack>

                      {historyLoading ? (
                        <Typography variant="caption" color="text.secondary">
                          Loading decision history...
                        </Typography>
                      ) : historyError ? (
                        <ErrorBanner
                          message={historyError}
                          onRetry={() => void loadHistory(selectedRequest.id)}
                        />
                      ) : history.length === 0 ? (
                        <Box sx={{ p: 1.75, borderRadius: 2.5, bgcolor: '#F7FAF6' }}>
                          <Typography variant="caption" color="text.secondary">
                            No moderation decisions recorded yet for this request.
                          </Typography>
                        </Box>
                      ) : (
                        <Stack spacing={1}>
                          {history.map((entry) => (
                            <Box
                              key={entry.id}
                              sx={{
                                p: 1.5,
                                borderRadius: 2.5,
                                border: '1px solid #DCE9DF',
                                bgcolor: '#F7FAF6',
                              }}
                            >
                              <Stack
                                direction="row"
                                justifyContent="space-between"
                                alignItems="center"
                                flexWrap="wrap"
                              >
                                <Typography variant="caption" fontWeight={700} color="secondary.main">
                                  {MODERATION_STATUS_LABELS[entry.previousStatus] ??
                                    entry.previousStatus}{' '}
                                  → {MODERATION_STATUS_LABELS[entry.decision] ?? entry.decision}
                                </Typography>
                                <Typography
                                  variant="caption"
                                  color="text.secondary"
                                  className="tabular-nums"
                                >
                                  {formatDateTime(entry.createdAt)}
                                </Typography>
                              </Stack>
                              <Typography variant="caption" color="text.secondary" display="block">
                                Moderator: {entry.adminName}
                              </Typography>
                              {entry.note ? (
                                <Typography variant="caption" color="text.primary" sx={{ mt: 0.5, display: 'block' }}>
                                  {entry.note}
                                </Typography>
                              ) : null}
                            </Box>
                          ))}
                        </Stack>
                      )}
                    </Box>
                  </Stack>
                </CardContent>
              </Card>
            ) : null}
          </Box>
        </Box>
      )}

      <ConfirmDialog
        open={pendingDecision !== null}
        title={
          pendingDecision
            ? `Confirm "${MODERATION_STATUS_LABELS[pendingDecision.decision]}" decision?`
            : ''
        }
        description={
          pendingDecision
            ? pendingDecision.decision === 'APPROVED'
              ? `Approving "${pendingDecision.request.institutionName}" (${formatInr(
                  pendingDecision.request.outstandingAmount
                )}) publishes it to the public discovery feed and records an audit event.`
              : pendingDecision.decision === 'REJECTED'
                ? `Rejecting "${pendingDecision.request.institutionName}" hides it from public discovery and notifies the beneficiary with your note: "${pendingDecision.effectiveNote}".`
                : `Updating "${pendingDecision.request.institutionName}" to ${
                    MODERATION_STATUS_LABELS[pendingDecision.decision]
                  } notifies the beneficiary and appends to the immutable audit log.`
            : ''
        }
        confirmLabel={
          pendingDecision
            ? `Confirm ${MODERATION_STATUS_LABELS[pendingDecision.decision]}`
            : 'Confirm'
        }
        tone={pendingDecision?.decision === 'REJECTED' ? 'danger' : 'primary'}
        busy={moderating}
        onCancel={() => setPendingDecision(null)}
        onConfirm={() => void confirmModerationSubmission()}
      />
    </Stack>
  );
}

function MetaCell({
  label,
  value,
  mono = false,
}: {
  label: string;
  value: string;
  mono?: boolean;
}) {
  return (
    <Box>
      <Typography variant="caption" fontWeight={700} color="text.secondary" display="block">
        {label}
      </Typography>
      <Typography
        variant="caption"
        fontWeight={600}
        className={mono ? 'font-mono' : 'tabular-nums'}
        sx={{ mt: 0.25, display: 'block', wordBreak: 'break-word' }}
      >
        {value}
      </Typography>
    </Box>
  );
}
