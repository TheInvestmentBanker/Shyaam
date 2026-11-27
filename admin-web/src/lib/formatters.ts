import type {
  AccountStatus,
  ModerationStatus,
  ReportCategory,
  ReportStatus,
  RequestCategory,
  UrgencyTier,
} from '@/types/admin';

const inrFormatter = new Intl.NumberFormat('en-IN', {
  style: 'currency',
  currency: 'INR',
  maximumFractionDigits: 0,
});

const dateTimeFormatter = new Intl.DateTimeFormat('en-IN', {
  dateStyle: 'medium',
  timeStyle: 'short',
});

const dateFormatter = new Intl.DateTimeFormat('en-IN', {
  dateStyle: 'medium',
});

export function formatInr(amount: number): string {
  if (!Number.isFinite(amount)) return '₹0';
  return inrFormatter.format(amount);
}

export function formatDateTime(timestampMs: number | null | undefined): string {
  if (!timestampMs || !Number.isFinite(timestampMs)) return '—';
  return dateTimeFormatter.format(new Date(timestampMs));
}

export function formatDate(timestampMs: number | null | undefined): string {
  if (!timestampMs || !Number.isFinite(timestampMs)) return '—';
  return dateFormatter.format(new Date(timestampMs));
}

export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes < 0) return '—';
  if (bytes === 0) return '0 B';
  if (bytes < 1024) return `${bytes} B`;
  const kb = bytes / 1024;
  if (kb < 1024) return `${Math.max(1, Math.round(kb))} KB`;
  return `${(kb / 1024).toFixed(2)} MB`;
}

export const MODERATION_STATUS_LABELS: Record<ModerationStatus, string> = {
  PENDING_REVIEW: 'Pending Review',
  APPROVED: 'Approved',
  NEEDS_CHANGES: 'Needs Changes',
  REJECTED: 'Rejected',
};

export const URGENCY_TIER_LABELS: Record<UrgencyTier, string> = {
  CRITICAL: 'Critical',
  URGENT: 'Urgent',
  UPCOMING: 'Upcoming',
  NORMAL: 'Normal',
};

export const CATEGORY_LABELS: Record<RequestCategory, string> = {
  EDUCATION: 'Education',
  HEALTHCARE: 'Healthcare',
  ELECTRICITY: 'Electricity',
  WATER: 'Water',
  HOUSEHOLD: 'Household',
  OTHER: 'Other',
};

export const REPORT_STATUS_LABELS: Record<ReportStatus, string> = {
  PENDING_REVIEW: 'Pending Review',
  INVESTIGATING: 'Investigating',
  RESOLVED: 'Resolved',
  DISMISSED: 'Dismissed',
};

export const REPORT_CATEGORY_LABELS: Record<ReportCategory, string> = {
  SUSPECTED_FRAUD: 'Suspected Fraud',
  FORGED_DOCUMENT: 'Forged Document',
  HARASSMENT: 'Harassment',
  DUPLICATE_REQUEST: 'Duplicate Request',
  PAYMENT_SOLICITATION: 'Payment Solicitation',
  OTHER: 'Other',
};

export const ACCOUNT_STATUS_LABELS: Record<AccountStatus, string> = {
  ACTIVE: 'Active',
  SUSPENDED: 'Suspended',
  UNDER_REVIEW: 'Under Review',
  DELETED: 'Deleted',
};

export function formatEventLabel(eventType: string): string {
  return eventType
    .split('_')
    .filter(Boolean)
    .map((part) => part.charAt(0).toUpperCase() + part.slice(1).toLowerCase())
    .join(' ');
}

export function getReportCategoryLabel(category: string): string {
  if (category in REPORT_CATEGORY_LABELS) {
    return REPORT_CATEGORY_LABELS[category as ReportCategory];
  }
  return formatEventLabel(category);
}

export function formatDurationSeconds(totalSeconds: number): string {
  if (!Number.isFinite(totalSeconds) || totalSeconds < 0) return '—';
  const days = Math.floor(totalSeconds / 86400);
  const hours = Math.floor((totalSeconds % 86400) / 3600);
  const mins = Math.floor((totalSeconds % 3600) / 60);
  const secs = Math.floor(totalSeconds % 60);
  if (days > 0) return `${days}d ${hours}h ${mins}m`;
  if (hours > 0) return `${hours}h ${mins}m`;
  if (mins > 0) return `${mins}m ${secs}s`;
  return `${secs}s`;
}
