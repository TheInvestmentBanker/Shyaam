'use client';

import React, { useCallback, useEffect, useMemo, useState } from 'react';
import Link from 'next/link';
import { usePathname, useRouter } from 'next/navigation';
import Alert from '@mui/material/Alert';
import AppBar from '@mui/material/AppBar';
import Badge from '@mui/material/Badge';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Chip from '@mui/material/Chip';
import Divider from '@mui/material/Divider';
import Drawer from '@mui/material/Drawer';
import IconButton from '@mui/material/IconButton';
import List from '@mui/material/List';
import ListItemButton from '@mui/material/ListItemButton';
import ListItemIcon from '@mui/material/ListItemIcon';
import ListItemText from '@mui/material/ListItemText';
import Popover from '@mui/material/Popover';
import Stack from '@mui/material/Stack';
import Toolbar from '@mui/material/Toolbar';
import Typography from '@mui/material/Typography';
import CampaignOutlinedIcon from '@mui/icons-material/CampaignOutlined';
import DashboardOutlinedIcon from '@mui/icons-material/DashboardOutlined';
import DnsOutlinedIcon from '@mui/icons-material/DnsOutlined';
import FactCheckOutlinedIcon from '@mui/icons-material/FactCheckOutlined';
import FlagOutlinedIcon from '@mui/icons-material/FlagOutlined';
import GroupOutlinedIcon from '@mui/icons-material/GroupOutlined';
import HistoryEduOutlinedIcon from '@mui/icons-material/HistoryEduOutlined';
import LogoutIcon from '@mui/icons-material/Logout';
import MenuIcon from '@mui/icons-material/Menu';
import NotificationsNoneOutlinedIcon from '@mui/icons-material/NotificationsNoneOutlined';
import ShieldOutlinedIcon from '@mui/icons-material/ShieldOutlined';
import VerifiedUserOutlinedIcon from '@mui/icons-material/VerifiedUserOutlined';
import { bffFetch } from '@/lib/api-client';
import {
  ADMIN_ROLE_LABELS,
  canAccessAdminRoute,
  resolveAdminRole,
} from '@/lib/rbac';
import type { AdminUser, OperationalAlert, OverviewMetrics } from '@/types/admin';

const DRAWER_WIDTH = 264;

interface NavItem {
  href: string;
  label: string;
  Icon: React.ComponentType<{ fontSize?: 'small' | 'inherit' | 'medium' | 'large' }>;
}

const NAV_ITEMS: NavItem[] = [
  { href: '/dashboard', label: 'Overview', Icon: DashboardOutlinedIcon },
  { href: '/requests', label: 'Moderation Queue', Icon: FactCheckOutlinedIcon },
  { href: '/users', label: 'Users & Access', Icon: GroupOutlinedIcon },
  { href: '/reports', label: 'Safety Reports', Icon: FlagOutlinedIcon },
  { href: '/ad-config', label: 'Ad Control Centre', Icon: CampaignOutlinedIcon },
  { href: '/infrastructure', label: 'Infrastructure', Icon: DnsOutlinedIcon },
  { href: '/audit-logs', label: 'Audit & Config', Icon: HistoryEduOutlinedIcon },
];

export function AdminShell({
  user,
  children,
}: {
  user: AdminUser;
  children: React.ReactNode;
}) {
  const pathname = usePathname();
  const router = useRouter();
  const [mobileOpen, setMobileOpen] = useState(false);
  const [signingOut, setSigningOut] = useState(false);
  const [alertsAnchorEl, setAlertsAnchorEl] = useState<HTMLElement | null>(null);
  const [alerts, setAlerts] = useState<OperationalAlert[]>([]);

  const effectiveRole = useMemo(() => resolveAdminRole(user), [user]);

  const visibleNavItems = useMemo(
    () => NAV_ITEMS.filter((item) => canAccessAdminRoute(effectiveRole, item.href)),
    [effectiveRole]
  );

  const loadAlerts = useCallback(async () => {
    try {
      const [overviewRes, healthRes] = await Promise.all([
        bffFetch<{ metrics: OverviewMetrics; operationalAlerts?: OperationalAlert[] }>(
          '/api/admin/overview',
          { redirectOnUnauthorized: false }
        ),
        bffFetch<{ status: string; backend: { reachable: boolean; database?: string } }>(
          '/api/health',
          { redirectOnUnauthorized: false }
        ),
      ]);
      const collected: OperationalAlert[] = [...(overviewRes.operationalAlerts ?? [])];
      if (!healthRes.backend.reachable || healthRes.status !== 'ok') {
        collected.unshift({
          id: 'backend-health-degraded',
          severity: 'error',
          title: 'Backend Service Degraded',
          detail: healthRes.backend.reachable
            ? `Database status: ${healthRes.backend.database ?? 'unknown'}`
            : 'Shyaam backend API is currently unreachable from Admin Web.',
          href: '/infrastructure',
        });
      }
      setAlerts(collected);
    } catch {
      // Non-blocking alert badge fetch
    }
  }, []);

  useEffect(() => {
    void loadAlerts();
  }, [loadAlerts, pathname]);

  async function handleSignOut() {
    setSigningOut(true);
    try {
      await fetch('/api/auth/logout', { method: 'POST' });
    } finally {
      router.replace('/login');
      router.refresh();
    }
  }

  const drawerContent = (
    <Box
      sx={{
        height: '100%',
        display: 'flex',
        flexDirection: 'column',
        bgcolor: 'background.paper',
        borderRight: '1px solid #DCE9DF',
      }}
    >
      <Box sx={{ px: 2.5, py: 2.5, display: 'flex', alignItems: 'center', gap: 1.5 }}>
        <Box
          sx={{
            width: 38,
            height: 38,
            borderRadius: 2.5,
            bgcolor: '#267A49',
            color: '#FFFFFF',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
          }}
        >
          <ShieldOutlinedIcon fontSize="small" />
        </Box>
        <Box>
          <Typography variant="subtitle1" fontWeight={700} color="secondary.main" lineHeight={1.2}>
            Shyaam Ops
          </Typography>
          <Typography variant="caption" color="text.secondary">
            Admin & Operations Centre
          </Typography>
        </Box>
      </Box>

      <Divider />

      <List sx={{ px: 1.5, py: 2, flex: 1 }}>
        {visibleNavItems.map(({ href, label, Icon }) => {
          const active = pathname === href || pathname.startsWith(`${href}/`);
          return (
            <ListItemButton
              key={href}
              component={Link}
              href={href}
              onClick={() => setMobileOpen(false)}
              selected={active}
              sx={{
                borderRadius: 2.5,
                mb: 0.5,
                py: 1.1,
                color: active ? '#285B40' : '#53675A',
                bgcolor: active ? '#E5F3E8' : 'transparent',
                '&.Mui-selected': {
                  bgcolor: '#E5F3E8',
                  color: '#285B40',
                  '&:hover': { bgcolor: '#DCEEE0' },
                },
              }}
            >
              <ListItemIcon sx={{ minWidth: 36, color: 'inherit' }}>
                <Icon fontSize="small" />
              </ListItemIcon>
              <ListItemText
                primary={label}
                primaryTypographyProps={{
                  fontSize: '0.875rem',
                  fontWeight: active ? 700 : 500,
                }}
              />
            </ListItemButton>
          );
        })}
      </List>

      <Divider />

      <Box sx={{ p: 2 }}>
        <Box
          sx={{
            p: 1.5,
            borderRadius: 2.5,
            bgcolor: '#F7FAF6',
            border: '1px solid #DCE9DF',
            mb: 1.5,
          }}
        >
          <Stack direction="row" spacing={1} alignItems="center" justifyContent="space-between">
            <Typography variant="subtitle2" fontWeight={700} noWrap>
              {user.displayName || user.fullName}
            </Typography>
            <Chip
              size="small"
              label={effectiveRole ? ADMIN_ROLE_LABELS[effectiveRole] : 'Admin'}
              sx={{
                height: 20,
                fontSize: '0.65rem',
                bgcolor: effectiveRole === 'SUPER_ADMIN' ? '#285B40' : '#E5F3E8',
                color: effectiveRole === 'SUPER_ADMIN' ? '#FFFFFF' : '#285B40',
              }}
            />
          </Stack>
          <Typography variant="caption" color="text.secondary" noWrap display="block" sx={{ mt: 0.4 }}>
            {user.email}
          </Typography>
        </Box>

        <Button
          fullWidth
          variant="outlined"
          color="inherit"
          startIcon={<LogoutIcon fontSize="small" />}
          disabled={signingOut}
          onClick={handleSignOut}
          sx={{ borderColor: '#DCE9DF', color: 'text.primary' }}
        >
          {signingOut ? 'Signing Out...' : 'Sign Out'}
        </Button>
      </Box>
    </Box>
  );

  return (
    <Box sx={{ display: 'flex', minHeight: '100vh', bgcolor: 'background.default' }}>
      <Box
        component="nav"
        aria-label="Admin sections"
        sx={{ width: { md: DRAWER_WIDTH }, flexShrink: { md: 0 } }}
      >
        <Drawer
          variant="temporary"
          open={mobileOpen}
          onClose={() => setMobileOpen(false)}
          ModalProps={{ keepMounted: true }}
          sx={{
            display: { xs: 'block', md: 'none' },
            '& .MuiDrawer-paper': { width: DRAWER_WIDTH, boxSizing: 'border-box' },
          }}
        >
          {drawerContent}
        </Drawer>
        <Drawer
          variant="permanent"
          open
          sx={{
            display: { xs: 'none', md: 'block' },
            '& .MuiDrawer-paper': {
              width: DRAWER_WIDTH,
              boxSizing: 'border-box',
              borderRight: 'none',
            },
          }}
        >
          {drawerContent}
        </Drawer>
      </Box>

      <Box sx={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column' }}>
        <AppBar
          position="sticky"
          color="inherit"
          elevation={0}
          sx={{
            bgcolor: 'rgba(255,255,255,0.92)',
            backdropFilter: 'blur(10px)',
            borderBottom: '1px solid #DCE9DF',
          }}
        >
          <Toolbar sx={{ justifyContent: 'space-between', gap: 1.5 }}>
            <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5 }}>
              <IconButton
                aria-label="Open navigation menu"
                onClick={() => setMobileOpen(true)}
                sx={{ display: { md: 'none' } }}
              >
                <MenuIcon />
              </IconButton>
              <Typography variant="subtitle1" fontWeight={700} color="secondary.main">
                Internal Operations & Governance
              </Typography>
            </Box>

            <Stack direction="row" spacing={1} alignItems="center">
              <IconButton
                aria-label="Operational alerts"
                size="small"
                onClick={(e) => setAlertsAnchorEl(e.currentTarget)}
                sx={{ border: '1px solid #DCE9DF' }}
              >
                <Badge badgeContent={alerts.length} color={alerts.some((a) => a.severity === 'error') ? 'error' : 'warning'}>
                  <NotificationsNoneOutlinedIcon fontSize="small" />
                </Badge>
              </IconButton>
              <Chip
                size="small"
                icon={<VerifiedUserOutlinedIcon fontSize="small" />}
                label={effectiveRole ? ADMIN_ROLE_LABELS[effectiveRole] : 'Verified Admin'}
                sx={{
                  bgcolor: '#E5F3E8',
                  color: '#285B40',
                  borderColor: '#BBDDC4',
                  border: '1px solid #BBDDC4',
                  fontWeight: 600,
                }}
              />
            </Stack>
          </Toolbar>
        </AppBar>

        <Popover
          open={Boolean(alertsAnchorEl)}
          anchorEl={alertsAnchorEl}
          onClose={() => setAlertsAnchorEl(null)}
          anchorOrigin={{ vertical: 'bottom', horizontal: 'right' }}
          transformOrigin={{ vertical: 'top', horizontal: 'right' }}
        >
          <Box sx={{ width: 340, p: 2 }}>
            <Typography variant="subtitle2" fontWeight={700} mb={1}>
              Operational Alerts ({alerts.length})
            </Typography>
            {alerts.length === 0 ? (
              <Alert severity="success" variant="outlined">
                No active operational alerts right now.
              </Alert>
            ) : (
              <Stack spacing={1}>
                {alerts.map((alertItem) => (
                  <Alert
                    key={alertItem.id}
                    severity={alertItem.severity}
                    variant="outlined"
                    sx={{ py: 0.5 }}
                    action={
                      alertItem.href ? (
                        <Button
                          size="small"
                          component={Link}
                          href={alertItem.href}
                          onClick={() => setAlertsAnchorEl(null)}
                        >
                          View
                        </Button>
                      ) : undefined
                    }
                  >
                    <Typography variant="caption" fontWeight={700} display="block">
                      {alertItem.title}
                    </Typography>
                    <Typography variant="caption">{alertItem.detail}</Typography>
                  </Alert>
                ))}
              </Stack>
            )}
          </Box>
        </Popover>

        <Box component="main" sx={{ p: { xs: 2, sm: 3, lg: 4 }, maxWidth: 1440, width: '100%' }}>
          {children}
        </Box>
      </Box>
    </Box>
  );
}
