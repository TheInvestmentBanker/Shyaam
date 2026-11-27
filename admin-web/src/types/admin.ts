export type AccountStatus = 'ACTIVE' | 'SUSPENDED' | 'UNDER_REVIEW' | 'DELETED';
export type PublicVisibility = 'ANONYMOUS' | 'FIRST_NAME_ONLY' | 'PUBLIC_NAME';
export type RecognitionPreference = 'PUBLIC_DISPLAY_NAME' | 'ANONYMOUS' | 'OPT_OUT';
export type AdminRole = 'SUPER_ADMIN' | 'MODERATOR' | 'OPERATIONS' | 'DEVELOPER';

export type RequestCategory =
  | 'EDUCATION'
  | 'HEALTHCARE'
  | 'ELECTRICITY'
  | 'WATER'
  | 'HOUSEHOLD'
  | 'OTHER';

export type ModerationStatus =
  | 'PENDING_REVIEW'
  | 'APPROVED'
  | 'REJECTED'
  | 'NEEDS_CHANGES';

export type UrgencyTier = 'CRITICAL' | 'URGENT' | 'UPCOMING' | 'NORMAL';

export type ReportStatus =
  | 'PENDING_REVIEW'
  | 'INVESTIGATING'
  | 'RESOLVED'
  | 'DISMISSED';

export type ReportCategory =
  | 'SUSPECTED_FRAUD'
  | 'FORGED_DOCUMENT'
  | 'HARASSMENT'
  | 'DUPLICATE_REQUEST'
  | 'PAYMENT_SOLICITATION'
  | 'OTHER';

export interface AdminUser {
  id: string;
  email: string;
  mobileNumber: string;
  fullName: string;
  displayName: string;
  city: string;
  state: string;
  publicVisibility: PublicVisibility;
  recognitionPreference: RecognitionPreference;
  isAdmin: boolean;
  adminRole?: AdminRole | null;
  roles: string[];
  emailVerified: boolean;
  accountStatus: AccountStatus;
  createdAt: number;
}

export interface OperationalAlert {
  id: string;
  severity: 'info' | 'warning' | 'error';
  title: string;
  detail: string;
  href?: string;
}

export interface OverviewMetrics {
  totalUsers: number;
  activeUsers?: number;
  suspendedUsers: number;
  underReviewUsers?: number;
  totalRequests: number;
  pendingVerificationRequests: number;
  approvedRequests?: number;
  rejectedRequests?: number;
  needsChangesRequests?: number;
  pendingReports: number;
  resolvedReports?: number;
  mutuallyConfirmedAssistance: number;
  pendingConnections?: number;
  activeUrgencyBoosts: number;
  storageTotalFiles?: number;
  storageImageFiles?: number;
  storagePdfFiles?: number;
  storageTrackedBytes?: number;
  storageMetricsAvailable?: boolean;
  storageProviderConfigured?: boolean;
  uploadsEnabled?: boolean;
  storageMode?: string;
  liveAdsEnabled?: boolean;
  rewardedUrgencyBoostEnabled?: boolean;
}

export interface BillImageMeta {
  id: string;
  filename: string;
  mimeType: string;
  sizeBytes: number;
  attachmentKind?: 'IMAGE' | 'PDF';
  pdfPageCount?: number | null;
  uploadedAt: number;
}

export interface AssistanceRequestItem {
  id: string;
  beneficiaryId: string;
  beneficiaryPublicLabel: string;
  category: RequestCategory;
  institutionName: string;
  billReference: string;
  billAmount: number;
  outstandingAmount: number;
  amountConfirmedSoFar: number;
  dueDate: number;
  description: string;
  city: string;
  state: string;
  hasDocument: boolean;
  documentFilename: string | null;
  imageCount: number;
  images: BillImageMeta[];
  helperBillVisibility?: boolean;
  publicVisibility: PublicVisibility;
  moderationStatus: ModerationStatus;
  moderationNote: string | null;
  moderatedAt: number | null;
  verificationStatus: string;
  assistanceStatus: string;
  urgencyTier: UrgencyTier;
  urgencyScore: number;
  boostUsed: boolean;
  boostActive: boolean;
  boostActiveUntil: number | null;
  createdAt: number;
  updatedAt: number;
}

export interface ModerationDecisionRecord {
  id: string;
  requestId: string;
  adminId: string | null;
  adminName: string;
  previousStatus: ModerationStatus;
  decision: ModerationStatus;
  note: string | null;
  createdAt: number;
}

export interface SafetyReportItem {
  id: string;
  reporterId: string;
  reporterName: string;
  reportedUserId: string;
  reportedName: string;
  assistanceRequestId: string | null;
  reportCategory: ReportCategory | string;
  description: string;
  status: ReportStatus;
  createdAt: number;
}

export interface AuditEventItem {
  id: string;
  actorId: string | null;
  actorName?: string | null;
  actorRole: string;
  eventType: string;
  targetType: string;
  targetId: string;
  metadata: Record<string, unknown> | null;
  createdAt: number;
}

export interface AdsRemoteConfig {
  liveAdsEnabled: boolean;
  appOpenEnabled: boolean;
  nativeFeedEnabled: boolean;
  interstitialEnabled: boolean;
  bannerEnabled: boolean;
  rewardedUrgencyBoostEnabled: boolean;
  appOpenFrequencyMinutes: number;
  interstitialCooldownSeconds: number;
  interstitialTabSwitchEveryN: number;
  nativeAdEveryNOrganicCards: number;
  rewardedFrequencyMinutes: number;
  urgencyBoostDurationMinutes: number;
  version?: number;
  updatedAt?: number | null;
}

export interface AdConfigHistoryEntry {
  id: string;
  eventType: string;
  actorId: string | null;
  actorName: string;
  actorRole: string;
  version: number | null;
  reason: string | null;
  changedFields: Record<string, { previous: unknown; next: unknown }> | null;
  previousConfig: AdsRemoteConfig | null;
  nextConfig: AdsRemoteConfig | null;
  rollbackFromAuditId: string | null;
  createdAt: number;
}

export interface AdsAnalyticsSummary {
  admobReporting: {
    configured: boolean;
    provider: string;
    status: string;
    message: string;
  };
  appTelemetry: {
    totalBoostTransactions: number;
    verifiedBoostTransactions: number;
    boostsLast24h: number;
    boostsLast7d: number;
    uniqueBoostedRequests: number;
    uniqueBoostedUsers: number;
    activeBoostsNow: number;
    recentBoosts: Array<{
      id: string;
      requestId: string;
      institutionName: string;
      urgencyTier: UrgencyTier | null;
      rewardItem: string;
      ssvVerified: boolean;
      boostStartsAt: number;
      boostExpiresAt: number;
      createdAt: number;
    }>;
  };
  activePolicy: {
    liveAdsEnabled: boolean;
    rewardedUrgencyBoostEnabled: boolean;
    configuredAdUnitSuffix: string;
    clickTriggeredRefreshAllowed: boolean;
  };
  limitations: string[];
}

export interface OpsThresholds {
  pendingModerationWarning: number;
  openReportsWarning: number;
  storageUsedMbWarning: number;
  storageObjectsWarning: number;
  monthlyBandwidthMbWarning: number;
}

export interface InfrastructureStatus {
  endpointSupported?: boolean;
  endpointNotice?: string | null;
  backend: {
    status: string;
    service: string;
    version: string | null;
    nodeEnv: string | null;
    isRender: boolean | null;
    backendTelemetryAvailable?: boolean;
    startedAt: number | null;
    uptimeSeconds: number | null;
    nodeVersion: string | null;
    recentErrorCount: number | null;
    recentErrors: Array<{
      id: string;
      method: string;
      path: string;
      statusCode: number;
      code: string;
      message: string;
      timestamp: number;
    }>;
  };
  database: {
    provider: string;
    connected: boolean;
    latencyMs: number | null;
    sizeBytes: number | null;
    sizeAvailable: boolean;
    tableCountsAvailable?: boolean;
    tableCounts: {
      users: number;
      assistanceRequests: number;
      documents: number;
      contactConsents: number;
      userReports: number;
      auditEvents: number;
    } | null;
    migrationsAvailable?: boolean;
    appliedMigrations: Array<{ version: string; appliedAt: number | null }>;
    availableMigrationFiles: string[];
    pendingMigrationFiles: string[];
  };
  storage: {
    providerSummary: {
      uploadsEnabled: boolean | null;
      storageMode: string | null;
      uploadPreset: string | null;
      folder: string | null;
      cloudNameConfigured: boolean | null;
      credentialsConfigured: boolean | null;
      providerUsageAvailable: boolean;
      providerUsage: {
        plan: string | null;
        lastUpdated: string | null;
        storageUsedBytes: number | null;
        storageLimitBytes: number | null;
        bandwidthUsedBytes: number | null;
        bandwidthLimitBytes: number | null;
        objectsUsed: number | null;
        objectsLimit: number | null;
        creditsUsed: number | null;
        creditsLimit: number | null;
      } | null;
      limitationReason: string | null;
    };
    appMetricsAvailable?: boolean;
    pdfPageMetricsAvailable?: boolean;
    appMetrics: {
      totalFiles: number;
      imageFiles: number;
      pdfFiles: number;
      totalPdfPages: number | null;
      totalTrackedBytes: number;
      uploadsLast24h: number | null;
      failedUploadsLast7d: number | null;
      byProvider: {
        cloudinary: number;
        localPrivate: number;
        oracleS3: number;
      } | null;
    } | null;
  };
  thresholdsAvailable?: boolean;
  thresholds: OpsThresholds | null;
  thresholdsUpdatedAt: number | null;
}

export interface UserDetailResponse {
  user: AdminUser;
  activity: {
    requestCount: number;
    recentRequests: Array<{
      id: string;
      category: RequestCategory;
      institutionName: string;
      billAmount: number;
      outstandingAmount: number;
      moderationStatus: ModerationStatus;
      assistanceStatus: string;
      helperBillVisibility: boolean;
      createdAt: number;
    }>;
    helpedCount: number;
    receivedCount: number;
    reportsAgainstCount: number;
    recentReportsAgainst: Array<{
      id: string;
      reportCategory: string;
      status: ReportStatus;
      createdAt: number;
    }>;
  };
}

export interface SystemConfigOverview {
  runtime: {
    nodeEnv: string;
    isRender: boolean;
    uploadsEnabled: boolean;
    storageMode: string;
    maxUploadBytes: number;
    maxAttachmentsPerRequest: number;
    maxImagesPerRequest: number;
    maxPdfsPerRequest: number;
    maxPdfPages: number;
    cloudinaryUploadPreset: string | null;
    cloudinaryFolder: string | null;
  };
  adsConfig: AdsRemoteConfig;
  opsThresholds: OpsThresholds;
}

export interface ApiErrorDetail {
  field?: string;
  message: string;
}

export interface ApiErrorResponse {
  error: {
    code: string;
    message: string;
    details?: ApiErrorDetail[];
  };
}
