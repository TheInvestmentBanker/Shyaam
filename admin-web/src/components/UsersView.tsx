'use client';

import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  Drawer,
  FormControl,
  InputAdornment,
  InputLabel,
  MenuItem,
  Select,
  Stack,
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
import AdminPanelSettingsOutlinedIcon from '@mui/icons-material/AdminPanelSettingsOutlined';
import CheckCircleOutlineIcon from '@mui/icons-material/CheckCircleOutline';
import DeleteForeverOutlinedIcon from '@mui/icons-material/DeleteForeverOutlined';
import InfoOutlinedIcon from '@mui/icons-material/InfoOutlined';
import PersonOffOutlinedIcon from '@mui/icons-material/PersonOffOutlined';
import PolicyOutlinedIcon from '@mui/icons-material/PolicyOutlined';
import RefreshIcon from '@mui/icons-material/Refresh';
import SearchIcon from '@mui/icons-material/Search';
import VerifiedUserOutlinedIcon from '@mui/icons-material/VerifiedUserOutlined';
import { bffFetch, BffApiError } from '@/lib/api-client';
import { formatDate, formatDateTime, formatInr } from '@/lib/formatters';
import {
  ADMIN_ROLES,
  ADMIN_ROLE_LABELS,
  hasAdminPermission,
  resolveAdminRole,
} from '@/lib/rbac';
import type {
  AccountStatus,
  AdminRole,
  AdminUser,
  UserDetailResponse,
} from '@/types/admin';
import {
  ConfirmDialog,
  EmptyState,
  ErrorBanner,
  SkeletonRows,
  SuccessBanner,
} from '@/components/StateViews';
import { AccountStatusBadge, Badge, ModerationStatusBadge } from '@/components/StatusBadge';

export function UsersView({
  currentAdminId,
  initialSearch = '',
  adminRole = 'SUPER_ADMIN',
}: {
  currentAdminId: string;
  initialSearch?: string;
  adminRole?: AdminRole;
}) {
  const canManageStatus = hasAdminPermission(adminRole, 'manage_user_status');
  const canDeleteUsers = hasAdminPermission(adminRole, 'delete_users');
  const canManageAdminRoles = hasAdminPermission(adminRole, 'manage_admin_roles');

  const [activeTab, setActiveTab] = useState<'directory' | 'admins'>('directory');
  const [users, setUsers] = useState<AdminUser[]>([]);
  const [adminAccounts, setAdminAccounts] = useState<AdminUser[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);

  const [searchQuery, setSearchQuery] = useState(initialSearch);
  const [statusFilter, setStatusFilter] = useState<'ALL' | AccountStatus>('ALL');
  const [pendingAction, setPendingAction] = useState<{
    user: AdminUser;
    nextStatus: 'ACTIVE' | 'SUSPENDED' | 'UNDER_REVIEW';
  } | null>(null);
  const [updating, setUpdating] = useState(false);

  const [detailOpen, setDetailOpen] = useState(false);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState<string | null>(null);
  const [selectedDetail, setSelectedDetail] = useState<UserDetailResponse | null>(null);

  const [deleteTarget, setDeleteTarget] = useState<AdminUser | null>(null);
  const [deleteConfirmText, setDeleteConfirmText] = useState('');
  const [deleteReason, setDeleteReason] = useState('');
  const [deleting, setDeleting] = useState(false);

  const [roleTarget, setRoleTarget] = useState<{
    user: AdminUser;
    nextRole: AdminRole | 'REVOKE';
  } | null>(null);
  const [roleReason, setRoleReason] = useState('');
  const [savingRole, setSavingRole] = useState(false);

  const loadUsers = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const usersRes = await bffFetch<{ items: AdminUser[] }>('/api/admin/users');
      setUsers(usersRes.items);
    } catch (err) {
      setError(err instanceof BffApiError ? err.message : 'Failed to load users directory.');
    } finally {
      setLoading(false);
    }
  }, []);

  const loadAdminAccounts = useCallback(async () => {
    if (!canManageAdminRoles) return;
    try {
      const adminsRes = await bffFetch<{ items: AdminUser[] }>('/api/admin/admin-accounts');
      setAdminAccounts(adminsRes.items);
    } catch (err) {
      setError(
        err instanceof BffApiError ? err.message : 'Failed to load administrator role roster.'
      );
    }
  }, [canManageAdminRoles]);

  useEffect(() => {
    void loadUsers();
  }, [loadUsers]);

  useEffect(() => {
    if (activeTab === 'admins' && canManageAdminRoles) {
      void loadAdminAccounts();
    }
  }, [activeTab, canManageAdminRoles, loadAdminAccounts]);

  const filteredUsers = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return users.filter((u) => {
      if (statusFilter !== 'ALL' && u.accountStatus !== statusFilter) return false;
      if (!q) return true;
      return (
        u.fullName.toLowerCase().includes(q) ||
        u.displayName.toLowerCase().includes(q) ||
        u.email.toLowerCase().includes(q) ||
        u.city.toLowerCase().includes(q) ||
        u.state.toLowerCase().includes(q) ||
        u.id.toLowerCase().includes(q)
      );
    });
  }, [users, statusFilter, searchQuery]);

  async function openUserDetail(userId: string) {
    setDetailOpen(true);
    setDetailLoading(true);
    setDetailError(null);
    try {
      const res = await bffFetch<UserDetailResponse>(
        `/api/admin/users/${encodeURIComponent(userId)}/detail`
      );
      setSelectedDetail(res);
    } catch (err) {
      setDetailError(
        err instanceof BffApiError ? err.message : 'Failed to load account profile and activity.'
      );
    } finally {
      setDetailLoading(false);
    }
  }

  async function applyUserStatus(
    user: AdminUser,
    nextStatus: 'ACTIVE' | 'SUSPENDED' | 'UNDER_REVIEW'
  ) {
    setUpdating(true);
    setError(null);
    setFeedback(null);
    try {
      await bffFetch(`/api/admin/users/${encodeURIComponent(user.id)}/status`, {
        method: 'POST',
        body: { status: nextStatus },
      });
      setPendingAction(null);
      setFeedback(`Updated account "${user.fullName}" to ${nextStatus}.`);
      await loadUsers();
    } catch (err) {
      setPendingAction(null);
      setError(err instanceof BffApiError ? err.message : 'Failed to update user account status.');
    } finally {
      setUpdating(false);
    }
  }

  async function confirmDeleteUser() {
    if (!deleteTarget) return;
    setDeleting(true);
    setError(null);
    setFeedback(null);
    try {
      await bffFetch(`/api/admin/users/${encodeURIComponent(deleteTarget.id)}/delete`, {
        method: 'POST',
        body: {
          confirmText: deleteConfirmText.trim(),
          reason: deleteReason.trim(),
        },
      });
      setFeedback(
        `Account "${deleteTarget.fullName}" has been permanently anonymized and all attachments removed.`
      );
      setDeleteTarget(null);
      setDeleteConfirmText('');
      setDeleteReason('');
      setDetailOpen(false);
      await loadUsers();
    } catch (err) {
      setError(err instanceof BffApiError ? err.message : 'Failed to anonymize account.');
    } finally {
      setDeleting(false);
    }
  }

  async function confirmRoleChange() {
    if (!roleTarget) return;
    setSavingRole(true);
    setError(null);
    setFeedback(null);
    try {
      const rolePayload = roleTarget.nextRole === 'REVOKE' ? null : roleTarget.nextRole;
      await bffFetch(
        `/api/admin/admin-accounts/${encodeURIComponent(roleTarget.user.id)}/role`,
        {
          method: 'POST',
          body: {
            role: rolePayload,
            ...(roleReason.trim() ? { reason: roleReason.trim() } : {}),
          },
        }
      );
      setFeedback(
        rolePayload
          ? `Updated "${roleTarget.user.fullName}" to ${ADMIN_ROLE_LABELS[rolePayload]}.`
          : `Revoked administrator access for "${roleTarget.user.fullName}".`
      );
      setRoleTarget(null);
      setRoleReason('');
      await Promise.all([loadUsers(), loadAdminAccounts()]);
    } catch (err) {
      setError(
        err instanceof BffApiError ? err.message : 'Failed to update administrator role.'
      );
    } finally {
      setSavingRole(false);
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
          <Typography variant="h1">Users & Access Governance</Typography>
          <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
            Manage account status, inspect assistance activity, and govern admin team roles
          </Typography>
        </Box>
        <Button
          variant="outlined"
          color="inherit"
          startIcon={<RefreshIcon />}
          disabled={loading}
          onClick={() => void loadUsers()}
          sx={{ borderColor: '#DCE9DF', bgcolor: 'background.paper' }}
        >
          Refresh Directory
        </Button>
      </Stack>

      {canManageAdminRoles ? (
        <Tabs
          value={activeTab}
          onChange={(_e, val) => setActiveTab(val)}
          sx={{ borderBottom: '1px solid #DCE9DF' }}
        >
          <Tab value="directory" label={`User Directory (${users.length})`} />
          <Tab
            value="admins"
            icon={<AdminPanelSettingsOutlinedIcon fontSize="small" />}
            iconPosition="start"
            label="Admin Team & RBAC"
          />
        </Tabs>
      ) : null}

      {feedback ? (
        <SuccessBanner message={feedback} onDismiss={() => setFeedback(null)} />
      ) : null}
      {error ? <ErrorBanner message={error} onRetry={() => void loadUsers()} /> : null}

      {activeTab === 'directory' ? (
        <>
          <Card>
            <CardContent sx={{ p: 2 }}>
              <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5} alignItems="center">
                <TextField
                  size="small"
                  fullWidth
                  placeholder="Search user name, email, city, state, or UUID..."
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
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
                <FormControl size="small" sx={{ minWidth: 190 }}>
                  <InputLabel id="user-status-filter-label">Account Status</InputLabel>
                  <Select
                    labelId="user-status-filter-label"
                    label="Account Status"
                    value={statusFilter}
                    onChange={(e) => setStatusFilter(e.target.value as 'ALL' | AccountStatus)}
                  >
                    <MenuItem value="ALL">All Statuses</MenuItem>
                    <MenuItem value="ACTIVE">Active</MenuItem>
                    <MenuItem value="UNDER_REVIEW">Under Review</MenuItem>
                    <MenuItem value="SUSPENDED">Suspended</MenuItem>
                  </Select>
                </FormControl>
              </Stack>
            </CardContent>
          </Card>

          {loading ? (
            <SkeletonRows rows={6} />
          ) : filteredUsers.length === 0 ? (
            <EmptyState
              title="No matching user accounts"
              description="Adjust your search query or status filter to inspect registered Shyaam members."
            />
          ) : (
            <Card>
              <TableContainer>
                <Table size="small" aria-label="Registered users table">
                  <TableHead sx={{ bgcolor: '#F7FAF6' }}>
                    <TableRow>
                      <TableCell sx={{ fontWeight: 700, py: 1.75 }}>Name & Email</TableCell>
                      <TableCell sx={{ fontWeight: 700, py: 1.75 }}>Location</TableCell>
                      <TableCell sx={{ fontWeight: 700, py: 1.75 }}>Role</TableCell>
                      <TableCell sx={{ fontWeight: 700, py: 1.75 }}>Status</TableCell>
                      <TableCell sx={{ fontWeight: 700, py: 1.75 }}>Joined</TableCell>
                      <TableCell align="right" sx={{ fontWeight: 700, py: 1.75 }}>
                        Actions
                      </TableCell>
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {filteredUsers.map((u) => {
                      const isSelf = u.id === currentAdminId;
                      const targetAdminRole = resolveAdminRole(u);
                      const protectedSuperAdmin =
                        u.isAdmin && targetAdminRole === 'SUPER_ADMIN' && adminRole !== 'SUPER_ADMIN';

                      return (
                        <TableRow key={u.id} hover>
                          <TableCell sx={{ py: 1.75 }}>
                            <Typography variant="body2" fontWeight={700}>
                              {u.fullName}
                            </Typography>
                            <Typography variant="caption" color="text.secondary" display="block">
                              {u.email}
                            </Typography>
                            <Typography
                              variant="caption"
                              color="text.secondary"
                              className="font-mono"
                              sx={{ fontSize: '0.7rem' }}
                            >
                              {u.id}
                            </Typography>
                          </TableCell>
                          <TableCell sx={{ py: 1.75 }}>
                            <Typography variant="caption" color="text.secondary">
                              {u.city || '—'}, {u.state || '—'}
                            </Typography>
                          </TableCell>
                          <TableCell sx={{ py: 1.75 }}>
                            {u.isAdmin ? (
                              <Badge tone="mint">
                                <Stack direction="row" spacing={0.5} alignItems="center">
                                  <VerifiedUserOutlinedIcon sx={{ fontSize: 13 }} />
                                  <span>
                                    {targetAdminRole ? ADMIN_ROLE_LABELS[targetAdminRole] : 'ADMIN'}
                                  </span>
                                </Stack>
                              </Badge>
                            ) : (
                              <Badge tone="neutral">COMMUNITY</Badge>
                            )}
                          </TableCell>
                          <TableCell sx={{ py: 1.75 }}>
                            <AccountStatusBadge status={u.accountStatus} />
                          </TableCell>
                          <TableCell sx={{ py: 1.75 }}>
                            <Typography
                              variant="caption"
                              color="text.secondary"
                              className="tabular-nums"
                            >
                              {formatDate(u.createdAt)}
                            </Typography>
                          </TableCell>
                          <TableCell align="right" sx={{ py: 1.75 }}>
                            <Stack direction="row" spacing={0.75} justifyContent="flex-end" flexWrap="wrap">
                              <Button
                                size="small"
                                variant="text"
                                startIcon={<InfoOutlinedIcon fontSize="small" />}
                                onClick={() => void openUserDetail(u.id)}
                              >
                                Inspect
                              </Button>

                              {isSelf ? (
                                <Typography variant="caption" color="text.secondary" fontWeight={600} sx={{ alignSelf: 'center' }}>
                                  Current Admin
                                </Typography>
                              ) : canManageStatus && !protectedSuperAdmin ? (
                                u.accountStatus === 'ACTIVE' ? (
                                  <>
                                    <Button
                                      size="small"
                                      variant="outlined"
                                      color="warning"
                                      startIcon={<PolicyOutlinedIcon fontSize="small" />}
                                      onClick={() =>
                                        setPendingAction({ user: u, nextStatus: 'UNDER_REVIEW' })
                                      }
                                    >
                                      Review
                                    </Button>
                                    <Button
                                      size="small"
                                      variant="outlined"
                                      color="error"
                                      startIcon={<PersonOffOutlinedIcon fontSize="small" />}
                                      onClick={() =>
                                        setPendingAction({ user: u, nextStatus: 'SUSPENDED' })
                                      }
                                      sx={{ bgcolor: '#FCEBEB', borderColor: '#F5C6C6' }}
                                    >
                                      Suspend
                                    </Button>
                                  </>
                                ) : (
                                  <Button
                                    size="small"
                                    variant="outlined"
                                    color="primary"
                                    startIcon={<CheckCircleOutlineIcon fontSize="small" />}
                                    onClick={() =>
                                      setPendingAction({ user: u, nextStatus: 'ACTIVE' })
                                    }
                                    sx={{ bgcolor: '#E5F3E8', borderColor: '#C5E3CE' }}
                                  >
                                    Restore
                                  </Button>
                                )
                              ) : null}

                              {canManageAdminRoles && !isSelf && u.accountStatus === 'ACTIVE' && !u.isAdmin ? (
                                <Button
                                  size="small"
                                  variant="outlined"
                                  onClick={() => setRoleTarget({ user: u, nextRole: 'MODERATOR' })}
                                >
                                  Grant Role
                                </Button>
                              ) : null}

                              {canDeleteUsers && !isSelf && targetAdminRole !== 'SUPER_ADMIN' ? (
                                <Button
                                  size="small"
                                  color="error"
                                  startIcon={<DeleteForeverOutlinedIcon fontSize="small" />}
                                  onClick={() => {
                                    setDeleteTarget(u);
                                    setDeleteConfirmText('');
                                    setDeleteReason('');
                                  }}
                                >
                                  Anonymize
                                </Button>
                              ) : null}
                            </Stack>
                          </TableCell>
                        </TableRow>
                      );
                    })}
                  </TableBody>
                </Table>
              </TableContainer>
            </Card>
          )}
        </>
      ) : (
        <Stack spacing={2}>
          <Alert severity="info" variant="outlined">
            Only <strong>Super Admin</strong> accounts can assign or revoke administrator roles.
            Ordinary administrators cannot escalate privileges or modify a Super Admin account.
          </Alert>
          <Card>
            <TableContainer>
              <Table size="small" aria-label="Administrator role roster">
                <TableHead sx={{ bgcolor: '#F7FAF6' }}>
                  <TableRow>
                    <TableCell sx={{ fontWeight: 700 }}>Administrator</TableCell>
                    <TableCell sx={{ fontWeight: 700 }}>Assigned Role</TableCell>
                    <TableCell sx={{ fontWeight: 700 }}>Status</TableCell>
                    <TableCell align="right" sx={{ fontWeight: 700 }}>
                      Role Governance
                    </TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {adminAccounts.map((adminAcc) => {
                    const isSelf = adminAcc.id === currentAdminId;
                    const resolved = resolveAdminRole(adminAcc) ?? 'SUPER_ADMIN';
                    return (
                      <TableRow key={adminAcc.id} hover>
                        <TableCell>
                          <Typography variant="body2" fontWeight={700}>
                            {adminAcc.fullName}
                          </Typography>
                          <Typography variant="caption" color="text.secondary">
                            {adminAcc.email}
                          </Typography>
                        </TableCell>
                        <TableCell>
                          <Chip
                            size="small"
                            label={ADMIN_ROLE_LABELS[resolved]}
                            color={resolved === 'SUPER_ADMIN' ? 'primary' : 'default'}
                          />
                        </TableCell>
                        <TableCell>
                          <AccountStatusBadge status={adminAcc.accountStatus} />
                        </TableCell>
                        <TableCell align="right">
                          {isSelf ? (
                            <Typography variant="caption" color="text.secondary" fontWeight={600}>
                              Current Super Admin (protected)
                            </Typography>
                          ) : (
                            <Stack direction="row" spacing={1} justifyContent="flex-end">
                              <FormControl size="small" sx={{ minWidth: 165 }}>
                                <Select
                                  aria-label={`Role for ${adminAcc.fullName}`}
                                  value={resolved}
                                  onChange={(e) =>
                                    setRoleTarget({
                                      user: adminAcc,
                                      nextRole: e.target.value as AdminRole | 'REVOKE',
                                    })
                                  }
                                >
                                  {ADMIN_ROLES.map((r) => (
                                    <MenuItem key={r} value={r}>
                                      {ADMIN_ROLE_LABELS[r]}
                                    </MenuItem>
                                  ))}
                                  <MenuItem value="REVOKE">Revoke Admin Access</MenuItem>
                                </Select>
                              </FormControl>
                            </Stack>
                          )}
                        </TableCell>
                      </TableRow>
                    );
                  })}
                </TableBody>
              </Table>
            </TableContainer>
          </Card>
        </Stack>
      )}

      {/* User Detail Drawer */}
      <Drawer
        anchor="right"
        open={detailOpen}
        onClose={() => setDetailOpen(false)}
        PaperProps={{ sx: { width: { xs: '100%', sm: 460 }, p: 3 } }}
      >
        <Typography variant="h2">Account Governance Detail</Typography>
        <Typography variant="caption" color="text.secondary" sx={{ mb: 2, display: 'block' }}>
          Private contact preferences (WhatsApp / alternative email / social links) are strictly
          omitted here.
        </Typography>
        <Divider sx={{ mb: 2 }} />
        {detailLoading ? (
          <Stack direction="row" spacing={1.5} alignItems="center">
            <CircularProgress size={20} />
            <Typography variant="body2">Loading activity summary...</Typography>
          </Stack>
        ) : detailError ? (
          <ErrorBanner message={detailError} />
        ) : selectedDetail ? (
          <Stack spacing={2.5}>
            <Box>
              <Typography variant="subtitle1" fontWeight={700}>
                {selectedDetail.user.fullName} ({selectedDetail.user.displayName})
              </Typography>
              <Typography variant="caption" color="text.secondary" display="block">
                {selectedDetail.user.email} • {selectedDetail.user.city}, {selectedDetail.user.state}
              </Typography>
              <Stack direction="row" spacing={1} mt={1} flexWrap="wrap">
                <AccountStatusBadge status={selectedDetail.user.accountStatus} />
                <Badge tone={selectedDetail.user.emailVerified ? 'success' : 'warning'}>
                  {selectedDetail.user.emailVerified ? 'Email Verified' : 'Unverified Email'}
                </Badge>
                <Badge tone="neutral">Joined {formatDate(selectedDetail.user.createdAt)}</Badge>
              </Stack>
            </Box>

            <Box
              sx={{
                display: 'grid',
                gridTemplateColumns: 'repeat(3, 1fr)',
                gap: 1,
                p: 1.5,
                borderRadius: 2.5,
                bgcolor: '#F7FAF6',
                border: '1px solid #DCE9DF',
              }}
            >
              <Box>
                <Typography variant="caption" color="text.secondary">
                  Requests
                </Typography>
                <Typography variant="h6" fontWeight={700}>
                  {selectedDetail.activity.requestCount}
                </Typography>
              </Box>
              <Box>
                <Typography variant="caption" color="text.secondary">
                  Helped / Received
                </Typography>
                <Typography variant="h6" fontWeight={700}>
                  {selectedDetail.activity.helpedCount} / {selectedDetail.activity.receivedCount}
                </Typography>
              </Box>
              <Box>
                <Typography variant="caption" color="text.secondary">
                  Safety Reports
                </Typography>
                <Typography
                  variant="h6"
                  fontWeight={700}
                  color={selectedDetail.activity.reportsAgainstCount > 0 ? 'error.main' : 'text.primary'}
                >
                  {selectedDetail.activity.reportsAgainstCount}
                </Typography>
              </Box>
            </Box>

            <Box>
              <Typography variant="subtitle2" fontWeight={700} mb={1}>
                Recent Assistance Requests
              </Typography>
              {selectedDetail.activity.recentRequests.length === 0 ? (
                <Typography variant="caption" color="text.secondary">
                  No requests submitted by this account.
                </Typography>
              ) : (
                <Stack spacing={1}>
                  {selectedDetail.activity.recentRequests.slice(0, 6).map((req) => (
                    <Box
                      key={req.id}
                      sx={{
                        p: 1.25,
                        borderRadius: 2,
                        border: '1px solid #DCE9DF',
                      }}
                    >
                      <Stack direction="row" justifyContent="space-between" alignItems="center">
                        <Typography variant="caption" fontWeight={700}>
                          {req.institutionName}
                        </Typography>
                        <ModerationStatusBadge status={req.moderationStatus} />
                      </Stack>
                      <Typography variant="caption" color="text.secondary" display="block">
                        {formatInr(req.outstandingAmount)} • {req.assistanceStatus} • Helper Bills:{' '}
                        {req.helperBillVisibility ? 'Shared' : 'Private'}
                      </Typography>
                    </Box>
                  ))}
                </Stack>
              )}
            </Box>

            {selectedDetail.activity.recentReportsAgainst.length > 0 ? (
              <Box>
                <Typography variant="subtitle2" fontWeight={700} mb={1}>
                  Safety Report Flags
                </Typography>
                <Stack spacing={1}>
                  {selectedDetail.activity.recentReportsAgainst.map((rep) => (
                    <Box
                      key={rep.id}
                      sx={{ p: 1.25, borderRadius: 2, border: '1px solid #F5C6C6', bgcolor: '#FCEBEB' }}
                    >
                      <Typography variant="caption" fontWeight={700} display="block">
                        {rep.reportCategory} ({rep.status})
                      </Typography>
                      <Typography variant="caption" color="text.secondary">
                        {formatDateTime(rep.createdAt)}
                      </Typography>
                    </Box>
                  ))}
                </Stack>
              </Box>
            ) : null}
          </Stack>
        ) : null}
      </Drawer>

      {/* Account Status Confirm Dialog */}
      <ConfirmDialog
        open={pendingAction !== null}
        title={
          pendingAction?.nextStatus === 'SUSPENDED'
            ? `Suspend ${pendingAction.user.fullName}?`
            : pendingAction?.nextStatus === 'UNDER_REVIEW'
              ? `Flag ${pendingAction.user.fullName} Under Review?`
              : `Restore ${pendingAction?.user.fullName} to Active?`
        }
        description={
          pendingAction?.nextStatus === 'SUSPENDED'
            ? 'Suspending immediately blocks authenticated API access on next request and revokes all active refresh tokens for this user.'
            : pendingAction?.nextStatus === 'UNDER_REVIEW'
              ? 'Marks this account for safety/trust review in the governance log.'
              : 'Restoring reactivates this user account so they can sign in and access community features again.'
        }
        confirmLabel={
          pendingAction?.nextStatus === 'SUSPENDED'
            ? 'Suspend Account'
            : pendingAction?.nextStatus === 'UNDER_REVIEW'
              ? 'Mark Under Review'
              : 'Restore Account'
        }
        tone={pendingAction?.nextStatus === 'SUSPENDED' ? 'danger' : 'primary'}
        busy={updating}
        onCancel={() => setPendingAction(null)}
        onConfirm={() => {
          if (pendingAction) {
            void applyUserStatus(pendingAction.user, pendingAction.nextStatus);
          }
        }}
      />

      {/* Super Admin Account Anonymize/Delete Dialog */}
      <Dialog
        open={deleteTarget !== null}
        onClose={() => !deleting && setDeleteTarget(null)}
        maxWidth="sm"
        fullWidth
      >
        <DialogTitle>Permanently Anonymize & Delete Account?</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <Alert severity="error" variant="outlined">
              This irreversible action anonymizes <strong>{deleteTarget?.fullName}</strong> (
              {deleteTarget?.email}), withdraws open assistance requests, deletes uploaded bill
              documents, revokes active consents & tokens, and logs an immutable audit event.
            </Alert>
            <TextField
              label="Type DELETE to confirm"
              size="small"
              value={deleteConfirmText}
              onChange={(e) => setDeleteConfirmText(e.target.value)}
            />
            <TextField
              label="Reason (minimum 5 characters, audit logged)"
              size="small"
              multiline
              minRows={2}
              value={deleteReason}
              onChange={(e) => setDeleteReason(e.target.value)}
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button disabled={deleting} onClick={() => setDeleteTarget(null)}>
            Cancel
          </Button>
          <Button
            color="error"
            variant="contained"
            disabled={
              deleting || deleteConfirmText.trim() !== 'DELETE' || deleteReason.trim().length < 5
            }
            onClick={() => void confirmDeleteUser()}
          >
            {deleting ? 'Anonymizing...' : 'Confirm Anonymize'}
          </Button>
        </DialogActions>
      </Dialog>

      {/* Admin Role Assignment Confirmation */}
      <Dialog
        open={roleTarget !== null}
        onClose={() => !savingRole && setRoleTarget(null)}
        maxWidth="sm"
        fullWidth
      >
        <DialogTitle>
          {roleTarget?.nextRole === 'REVOKE'
            ? `Revoke Administrator Access for ${roleTarget.user.fullName}?`
            : `Assign ${roleTarget ? ADMIN_ROLE_LABELS[roleTarget.nextRole as AdminRole] : ''} Role?`}
        </DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <Typography variant="body2" color="text.secondary">
              Server-side RBAC changes take effect on subsequent API and Operations Centre
              requests and are recorded permanently in the audit log.
            </Typography>
            <TextField
              label="Governance Reason (optional)"
              size="small"
              value={roleReason}
              onChange={(e) => setRoleReason(e.target.value)}
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button disabled={savingRole} onClick={() => setRoleTarget(null)}>
            Cancel
          </Button>
          <Button
            variant="contained"
            color={roleTarget?.nextRole === 'REVOKE' ? 'error' : 'primary'}
            disabled={savingRole}
            onClick={() => void confirmRoleChange()}
          >
            {savingRole ? 'Updating...' : 'Confirm Role Change'}
          </Button>
        </DialogActions>
      </Dialog>
    </Stack>
  );
}
