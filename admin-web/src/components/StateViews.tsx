'use client';

import React from 'react';
import Alert from '@mui/material/Alert';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Card from '@mui/material/Card';
import CardContent from '@mui/material/CardContent';
import Dialog from '@mui/material/Dialog';
import DialogActions from '@mui/material/DialogActions';
import DialogContent from '@mui/material/DialogContent';
import DialogContentText from '@mui/material/DialogContentText';
import DialogTitle from '@mui/material/DialogTitle';
import Skeleton from '@mui/material/Skeleton';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import InboxOutlinedIcon from '@mui/icons-material/InboxOutlined';
import RefreshIcon from '@mui/icons-material/Refresh';

export function ErrorBanner({
  message,
  onRetry,
}: {
  message: string;
  onRetry?: () => void;
}) {
  return (
    <Alert
      severity="error"
      variant="outlined"
      sx={{
        bgcolor: '#FCEBEB',
        borderColor: '#F5C6C6',
        color: '#9B3B3B',
        borderRadius: 3,
      }}
      action={
        onRetry ? (
          <Button
            color="error"
            size="small"
            variant="outlined"
            startIcon={<RefreshIcon fontSize="small" />}
            onClick={onRetry}
          >
            Retry
          </Button>
        ) : undefined
      }
    >
      {message}
    </Alert>
  );
}

export function SuccessBanner({
  message,
  onDismiss,
}: {
  message: string;
  onDismiss?: () => void;
}) {
  return (
    <Alert
      role="status"
      severity="success"
      variant="outlined"
      onClose={onDismiss}
      sx={{
        bgcolor: '#E5F3E8',
        borderColor: '#C5E3CE',
        color: '#206645',
        borderRadius: 3,
      }}
    >
      {message}
    </Alert>
  );
}

export function EmptyState({
  title,
  description,
  action,
}: {
  title: string;
  description: string;
  action?: React.ReactNode;
}) {
  return (
    <Card
      sx={{
        borderStyle: 'dashed',
        textAlign: 'center',
        py: 5,
        px: 3,
      }}
    >
      <CardContent>
        <Box
          sx={{
            mx: 'auto',
            mb: 2,
            width: 48,
            height: 48,
            borderRadius: '50%',
            bgcolor: '#E5F3E8',
            color: '#285B40',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
          }}
        >
          <InboxOutlinedIcon />
        </Box>
        <Typography variant="subtitle1" fontWeight={700} color="text.primary">
          {title}
        </Typography>
        <Typography variant="body2" color="text.secondary" sx={{ mt: 0.75, maxWidth: 420, mx: 'auto' }}>
          {description}
        </Typography>
        {action ? <Box sx={{ mt: 2.5 }}>{action}</Box> : null}
      </CardContent>
    </Card>
  );
}

export function SkeletonCards({ count = 6 }: { count?: number }) {
  return (
    <Box
      sx={{
        display: 'grid',
        gap: 2,
        gridTemplateColumns: {
          xs: '1fr',
          sm: 'repeat(2, 1fr)',
          lg: 'repeat(3, 1fr)',
        },
      }}
    >
      {Array.from({ length: count }).map((_, idx) => (
        <Card key={idx}>
          <CardContent>
            <Skeleton variant="text" width="45%" height={20} />
            <Skeleton variant="text" width="30%" height={40} sx={{ mt: 1 }} />
            <Skeleton variant="text" width="70%" height={18} sx={{ mt: 1 }} />
          </CardContent>
        </Card>
      ))}
    </Box>
  );
}

export function SkeletonRows({ rows = 5 }: { rows?: number }) {
  return (
    <Stack spacing={1.5}>
      {Array.from({ length: rows }).map((_, idx) => (
        <Card key={idx}>
          <CardContent>
            <Stack direction="row" justifyContent="space-between" alignItems="center" spacing={2}>
              <Box sx={{ flex: 1 }}>
                <Skeleton variant="text" width="42%" height={24} />
                <Skeleton variant="text" width="68%" height={18} />
              </Box>
              <Skeleton variant="rounded" width={96} height={26} />
            </Stack>
          </CardContent>
        </Card>
      ))}
    </Stack>
  );
}

export function ConfirmDialog({
  open,
  title,
  description,
  confirmLabel = 'Confirm',
  tone = 'primary',
  busy = false,
  onConfirm,
  onCancel,
}: {
  open: boolean;
  title: string;
  description: string;
  confirmLabel?: string;
  tone?: 'primary' | 'danger';
  busy?: boolean;
  onConfirm: () => void;
  onCancel: () => void;
}) {
  return (
    <Dialog
      open={open}
      onClose={busy ? undefined : onCancel}
      maxWidth="xs"
      fullWidth
      aria-labelledby="confirm-dialog-title"
    >
      <DialogTitle id="confirm-dialog-title" sx={{ fontWeight: 700 }}>
        {title}
      </DialogTitle>
      <DialogContent>
        <DialogContentText sx={{ color: 'text.secondary', fontSize: '0.9rem' }}>
          {description}
        </DialogContentText>
      </DialogContent>
      <DialogActions sx={{ px: 3, pb: 2.5 }}>
        <Button onClick={onCancel} disabled={busy} variant="outlined" color="inherit">
          Cancel
        </Button>
        <Button
          onClick={onConfirm}
          disabled={busy}
          variant="contained"
          color={tone === 'danger' ? 'error' : 'primary'}
        >
          {busy ? 'Applying...' : confirmLabel}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
