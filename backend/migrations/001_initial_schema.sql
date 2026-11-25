-- ============================================================================
-- Shyaam Production PostgreSQL Schema — Migration 001 (Initial Production Schema)
-- Authoritative database for real multi-user operation (zero seeded dummy data).
-- ============================================================================

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- 1. Schema Migrations Tracking
CREATE TABLE IF NOT EXISTS schema_migrations (
    version TEXT PRIMARY KEY,
    applied_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 2. Users (Unified account: every user can both help others and request assistance)
CREATE TABLE IF NOT EXISTS users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email TEXT NOT NULL UNIQUE,
    mobile_number TEXT NOT NULL,
    password_hash TEXT NOT NULL,
    full_name TEXT NOT NULL,
    display_name TEXT NOT NULL,
    city TEXT NOT NULL DEFAULT '',
    state TEXT NOT NULL DEFAULT '',
    profile_image_key TEXT,
    public_visibility TEXT NOT NULL DEFAULT 'FIRST_NAME_ONLY'
        CHECK (public_visibility IN ('ANONYMOUS', 'FIRST_NAME_ONLY', 'PUBLIC_NAME')),
    recognition_preference TEXT NOT NULL DEFAULT 'PUBLIC_DISPLAY_NAME'
        CHECK (recognition_preference IN ('PUBLIC_DISPLAY_NAME', 'ANONYMOUS', 'OPT_OUT')),
    is_admin BOOLEAN NOT NULL DEFAULT FALSE,
    email_verified BOOLEAN NOT NULL DEFAULT FALSE,
    account_status TEXT NOT NULL DEFAULT 'ACTIVE'
        CHECK (account_status IN ('ACTIVE', 'SUSPENDED', 'UNDER_REVIEW', 'DELETED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_users_email_lower ON users (LOWER(email));
CREATE INDEX IF NOT EXISTS idx_users_status ON users (account_status);

-- 3. Refresh Tokens (Hashed token storage with rotation & revocation)
CREATE TABLE IF NOT EXISTS refresh_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash TEXT NOT NULL UNIQUE,
    device_info TEXT,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_refresh_tokens_user ON refresh_tokens (user_id);
CREATE INDEX IF NOT EXISTS idx_refresh_tokens_expires ON refresh_tokens (expires_at);

-- 4. Password Reset & Email Verification Tokens
CREATE TABLE IF NOT EXISTS auth_action_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_type TEXT NOT NULL CHECK (token_type IN ('PASSWORD_RESET', 'EMAIL_VERIFY')),
    token_hash TEXT NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_auth_action_tokens_user ON auth_action_tokens (user_id, token_type);

-- 5. Private Documents (Never stored as Base64 in PostgreSQL; metadata & checksums only)
CREATE TABLE IF NOT EXISTS documents (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    storage_provider TEXT NOT NULL CHECK (storage_provider IN ('local_private', 'oracle_s3')),
    storage_key TEXT NOT NULL UNIQUE,
    original_filename TEXT NOT NULL,
    mime_type TEXT NOT NULL,
    size_bytes INTEGER NOT NULL CHECK (size_bytes > 0 AND size_bytes <= 5242880),
    sha256_checksum TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_documents_owner ON documents (owner_id);

-- 6. Assistance Requests
CREATE TABLE IF NOT EXISTS assistance_requests (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    beneficiary_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    category TEXT NOT NULL CHECK (category IN ('EDUCATION', 'HEALTHCARE', 'ELECTRICITY', 'WATER', 'HOUSEHOLD', 'OTHER')),
    institution_name TEXT NOT NULL,
    bill_reference TEXT NOT NULL,
    bill_amount NUMERIC(12, 2) NOT NULL CHECK (bill_amount > 0),
    outstanding_amount NUMERIC(12, 2) NOT NULL CHECK (outstanding_amount > 0 AND outstanding_amount <= bill_amount),
    amount_confirmed_so_far NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (amount_confirmed_so_far >= 0),
    due_date TIMESTAMPTZ NOT NULL,
    description TEXT NOT NULL,
    city TEXT NOT NULL,
    state TEXT NOT NULL,
    document_id UUID REFERENCES documents(id) ON DELETE SET NULL,
    public_visibility TEXT NOT NULL DEFAULT 'FIRST_NAME_ONLY'
        CHECK (public_visibility IN ('ANONYMOUS', 'FIRST_NAME_ONLY', 'PUBLIC_NAME')),
    verification_status TEXT NOT NULL DEFAULT 'SUBMITTED'
        CHECK (verification_status IN ('SUBMITTED', 'UNDER_REVIEW', 'VERIFIED', 'DOCUMENT_MATCHED', 'REJECTED')),
    assistance_status TEXT NOT NULL DEFAULT 'AVAILABLE'
        CHECK (assistance_status IN (
            'DRAFT', 'SUBMITTED', 'UNDER_REVIEW', 'AVAILABLE',
            'CONTACT_REQUESTED', 'CONNECTED', 'ASSISTANCE_IN_PROGRESS',
            'HELP_REPORTED', 'MUTUALLY_CONFIRMED', 'DOCUMENTED',
            'CLOSED', 'REJECTED', 'EXPIRED', 'WITHDRAWN'
        )),
    urgency_tier TEXT NOT NULL DEFAULT 'NORMAL'
        CHECK (urgency_tier IN ('CRITICAL', 'URGENT', 'UPCOMING', 'NORMAL')),
    urgency_score NUMERIC(10, 4) NOT NULL DEFAULT 0,
    boost_used BOOLEAN NOT NULL DEFAULT FALSE,
    boost_active_until TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Prevent duplicate active requests for the exact same bill reference by the same user
CREATE UNIQUE INDEX IF NOT EXISTS idx_unique_active_bill_per_user
    ON assistance_requests (beneficiary_id, LOWER(institution_name), LOWER(bill_reference))
    WHERE assistance_status NOT IN ('CLOSED', 'REJECTED', 'EXPIRED', 'WITHDRAWN');

CREATE INDEX IF NOT EXISTS idx_requests_feed_ranking
    ON assistance_requests (assistance_status, urgency_tier, urgency_score DESC, due_date ASC);
CREATE INDEX IF NOT EXISTS idx_requests_filters
    ON assistance_requests (state, city, category, verification_status);
CREATE INDEX IF NOT EXISTS idx_requests_beneficiary
    ON assistance_requests (beneficiary_id, created_at DESC);

-- 7. Contact Requests (Consent-gated help offers)
CREATE TABLE IF NOT EXISTS contact_requests (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    donor_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    beneficiary_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    assistance_request_id UUID NOT NULL REFERENCES assistance_requests(id) ON DELETE CASCADE,
    introduction_message TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED', 'CANCELLED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    accepted_at TIMESTAMPTZ,
    rejected_at TIMESTAMPTZ,
    CHECK (donor_id <> beneficiary_id)
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_unique_active_contact_offer
    ON contact_requests (donor_id, assistance_request_id)
    WHERE status IN ('PENDING', 'ACCEPTED');

CREATE INDEX IF NOT EXISTS idx_contact_requests_beneficiary ON contact_requests (beneficiary_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_contact_requests_donor ON contact_requests (donor_id, created_at DESC);

-- 8. Contact Consents (Strict server-side enforcement of contact disclosure)
CREATE TABLE IF NOT EXISTS contact_consents (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    contact_request_id UUID NOT NULL UNIQUE REFERENCES contact_requests(id) ON DELETE CASCADE,
    beneficiary_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    selected_channels TEXT[] NOT NULL,
    shared_contact_detail TEXT NOT NULL,
    consent_status TEXT NOT NULL DEFAULT 'GRANTED'
        CHECK (consent_status IN ('GRANTED', 'REVOKED', 'EXPIRED')),
    granted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    revoked_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_contact_consents_request ON contact_consents (contact_request_id, consent_status);

-- 9. Assistance Records (Direct peer-to-peer mutual confirmation records)
CREATE TABLE IF NOT EXISTS assistance_records (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    assistance_request_id UUID NOT NULL REFERENCES assistance_requests(id) ON DELETE CASCADE,
    donor_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    beneficiary_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reported_amount NUMERIC(12, 2) NOT NULL CHECK (reported_amount > 0),
    donor_confirmation BOOLEAN NOT NULL DEFAULT TRUE,
    beneficiary_confirmation BOOLEAN NOT NULL DEFAULT FALSE,
    evidence_reference TEXT,
    is_independently_documented BOOLEAN NOT NULL DEFAULT FALSE,
    confirmation_status TEXT NOT NULL DEFAULT 'PENDING_CONFIRMATION'
        CHECK (confirmation_status IN (
            'PENDING_CONFIRMATION', 'MUTUALLY_CONFIRMED',
            'PARTIALLY_CONFIRMED', 'DISPUTED', 'DOCUMENTED_SETTLEMENT'
        )),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CHECK (donor_id <> beneficiary_id)
);

CREATE INDEX IF NOT EXISTS idx_records_leaderboard
    ON assistance_records (confirmation_status, updated_at DESC, donor_id);
CREATE INDEX IF NOT EXISTS idx_records_request ON assistance_records (assistance_request_id);
CREATE INDEX IF NOT EXISTS idx_records_donor ON assistance_records (donor_id);
CREATE INDEX IF NOT EXISTS idx_records_beneficiary ON assistance_records (beneficiary_id);

-- 10. Rewarded Ad SSV Transactions (Idempotent, replay-protected urgency boosts)
CREATE TABLE IF NOT EXISTS rewarded_ad_transactions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    transaction_id TEXT NOT NULL UNIQUE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    request_id UUID NOT NULL REFERENCES assistance_requests(id) ON DELETE CASCADE,
    ad_unit_id TEXT NOT NULL,
    reward_item TEXT NOT NULL,
    reward_amount INTEGER NOT NULL DEFAULT 1,
    ssv_verified BOOLEAN NOT NULL DEFAULT FALSE,
    ssv_key_id TEXT,
    boost_starts_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    boost_expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_rewarded_tx_user_time ON rewarded_ad_transactions (user_id, created_at DESC);
CREATE UNIQUE INDEX IF NOT EXISTS idx_rewarded_tx_one_per_request ON rewarded_ad_transactions (request_id);

-- 11. Notifications
CREATE TABLE IF NOT EXISTS notifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title TEXT NOT NULL,
    message TEXT NOT NULL,
    notification_type TEXT NOT NULL,
    related_id TEXT,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_notifications_user_unread ON notifications (user_id, is_read, created_at DESC);

-- 12. FCM Device Tokens
CREATE TABLE IF NOT EXISTS fcm_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token TEXT NOT NULL UNIQUE,
    platform TEXT NOT NULL DEFAULT 'android',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 13. Safety & Fraud Reports
CREATE TABLE IF NOT EXISTS user_reports (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    reporter_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reported_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    assistance_request_id UUID REFERENCES assistance_requests(id) ON DELETE SET NULL,
    report_category TEXT NOT NULL,
    description TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'PENDING_REVIEW'
        CHECK (status IN ('PENDING_REVIEW', 'INVESTIGATING', 'RESOLVED', 'DISMISSED')),
    reviewed_by UUID REFERENCES users(id) ON DELETE SET NULL,
    reviewed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_reports_status ON user_reports (status, created_at DESC);

-- 14. Immutable Audit Log (Append-Only)
CREATE TABLE IF NOT EXISTS audit_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id UUID REFERENCES users(id) ON DELETE SET NULL,
    actor_role TEXT NOT NULL,
    event_type TEXT NOT NULL,
    target_type TEXT NOT NULL,
    target_id TEXT NOT NULL,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    ip_address TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_audit_events_time ON audit_events (created_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_events_target ON audit_events (target_type, target_id);

-- 15. Remote Feature Configuration
CREATE TABLE IF NOT EXISTS remote_config (
    key TEXT PRIMARY KEY,
    value JSONB NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO remote_config (key, value)
VALUES (
    'ads',
    '{
      "liveAdsEnabled": false,
      "appOpenEnabled": true,
      "nativeFeedEnabled": true,
      "interstitialEnabled": true,
      "bannerEnabled": true,
      "rewardedUrgencyBoostEnabled": false,
      "appOpenFrequencyMinutes": 240,
      "interstitialCooldownSeconds": 300,
      "interstitialTabSwitchEveryN": 10,
      "nativeAdEveryNOrganicCards": 7,
      "rewardedFrequencyMinutes": 240,
      "urgencyBoostDurationMinutes": 10
    }'::jsonb
)
ON CONFLICT (key) DO NOTHING;
