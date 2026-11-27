'use client';

import React from 'react';
import Chip from '@mui/material/Chip';
import type {
  AccountStatus,
  ModerationStatus,
  ReportStatus,
  RequestCategory,
  UrgencyTier,
} from '@/types/admin';
import {
  ACCOUNT_STATUS_LABELS,
  CATEGORY_LABELS,
  MODERATION_STATUS_LABELS,
  REPORT_STATUS_LABELS,
  URGENCY_TIER_LABELS,
} from '@/lib/formatters';

type Tone = 'success' | 'warning' | 'error' | 'info' | 'neutral' | 'mint';

const TONE_SX: Record<Tone, { bgcolor: string; color: string; borderColor: string }> = {
  success: { bgcolor: '#E5F3E8', color: '#27865B', borderColor: '#C5E3CE' },
  warning: { bgcolor: '#FDF6E7', color: '#A87216', borderColor: '#F4DFB4' },
  error: { bgcolor: '#FCEBEB', color: '#C65353', borderColor: '#F5C6C6' },
  info: { bgcolor: '#EBF4FA', color: '#2D79A8', borderColor: '#C4DFEF' },
  neutral: { bgcolor: '#F0F4F1', color: '#53675A', borderColor: '#DCE9DF' },
  mint: { bgcolor: '#E5F3E8', color: '#285B40', borderColor: '#BBDDC4' },
};

export function Badge({
  children,
  tone = 'neutral',
}: {
  children: React.ReactNode;
  tone?: Tone;
}) {
  const styles = TONE_SX[tone];
  return (
    <Chip
      size="small"
      variant="outlined"
      label={children}
      sx={{
        bgcolor: styles.bgcolor,
        color: styles.color,
        borderColor: styles.borderColor,
        fontSize: '0.72rem',
        height: 24,
      }}
    />
  );
}

export function ModerationStatusBadge({ status }: { status: ModerationStatus }) {
  const toneMap: Record<ModerationStatus, Tone> = {
    APPROVED: 'success',
    PENDING_REVIEW: 'warning',
    NEEDS_CHANGES: 'info',
    REJECTED: 'error',
  };
  return (
    <Badge tone={toneMap[status] ?? 'neutral'}>
      {MODERATION_STATUS_LABELS[status] ?? status}
    </Badge>
  );
}

export function UrgencyBadge({ tier }: { tier: UrgencyTier }) {
  const toneMap: Record<UrgencyTier, Tone> = {
    CRITICAL: 'error',
    URGENT: 'warning',
    UPCOMING: 'info',
    NORMAL: 'neutral',
  };
  return <Badge tone={toneMap[tier] ?? 'neutral'}>{URGENCY_TIER_LABELS[tier] ?? tier}</Badge>;
}

export function ReportStatusBadge({ status }: { status: ReportStatus }) {
  const toneMap: Record<ReportStatus, Tone> = {
    PENDING_REVIEW: 'error',
    INVESTIGATING: 'warning',
    RESOLVED: 'success',
    DISMISSED: 'neutral',
  };
  return (
    <Badge tone={toneMap[status] ?? 'neutral'}>
      {REPORT_STATUS_LABELS[status] ?? status}
    </Badge>
  );
}

export function AccountStatusBadge({ status }: { status: AccountStatus }) {
  const toneMap: Record<AccountStatus, Tone> = {
    ACTIVE: 'success',
    SUSPENDED: 'error',
    UNDER_REVIEW: 'warning',
    DELETED: 'neutral',
  };
  return (
    <Badge tone={toneMap[status] ?? 'neutral'}>
      {ACCOUNT_STATUS_LABELS[status] ?? status}
    </Badge>
  );
}

export function CategoryBadge({ category }: { category: RequestCategory }) {
  return <Badge tone="mint">{CATEGORY_LABELS[category] ?? category}</Badge>;
}
