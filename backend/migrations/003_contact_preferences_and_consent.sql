-- ============================================================================
-- Shyaam Production PostgreSQL Schema — Migration 003
-- Adds per-request private beneficiary contact preferences and structured
-- per-helper contact-sharing consent fields while preserving full backward
-- compatibility with existing clients and historical consent audit records.
--
-- IMPORTANT: Review carefully before executing against Neon PostgreSQL.
-- Do NOT execute automatically; apply via `npm --prefix backend run migrate`
-- only after explicit approval.
-- ============================================================================

-- 1. Private Per-Request Beneficiary Contact Preferences
-- Stored strictly per assistance_request (never automatically copied onto
-- public user profiles and never exposed in public discovery responses).
CREATE TABLE IF NOT EXISTS request_contact_preferences (
    request_id UUID PRIMARY KEY REFERENCES assistance_requests(id) ON DELETE CASCADE,
    beneficiary_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    whatsapp_number TEXT
        CHECK (whatsapp_number IS NULL OR whatsapp_number ~ '^\+[1-9][0-9]{6,14}$'),
    alternative_email TEXT
        CHECK (alternative_email IS NULL OR (length(trim(alternative_email)) BETWEEN 5 AND 254 AND position('@' IN alternative_email) > 1)),
    instagram_url TEXT
        CHECK (instagram_url IS NULL OR instagram_url ~ '^https://instagram\.com/[A-Za-z0-9._]{1,30}$'),
    facebook_url TEXT
        CHECK (facebook_url IS NULL OR facebook_url ~ '^https://facebook\.com/.+$'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_request_primary_contact_required
        CHECK (whatsapp_number IS NOT NULL OR alternative_email IS NOT NULL)
);

CREATE INDEX IF NOT EXISTS idx_request_contact_prefs_beneficiary
    ON request_contact_preferences (beneficiary_id);

-- 2. Extend Existing contact_consents Table for Explicit Per-Helper Structured Sharing
-- Preserves all existing columns (id, contact_request_id, beneficiary_id,
-- selected_channels, shared_contact_detail, consent_status, granted_at, revoked_at)
-- so existing records and legacy clients remain intact.
ALTER TABLE contact_consents
    ADD COLUMN IF NOT EXISTS assistance_request_id UUID REFERENCES assistance_requests(id) ON DELETE CASCADE;

ALTER TABLE contact_consents
    ADD COLUMN IF NOT EXISTS donor_id UUID REFERENCES users(id) ON DELETE CASCADE;

ALTER TABLE contact_consents
    ADD COLUMN IF NOT EXISTS shared_methods JSONB NOT NULL DEFAULT '{}'::jsonb;

ALTER TABLE contact_consents
    ALTER COLUMN shared_contact_detail SET DEFAULT '';

-- Backfill assistance_request_id and donor_id on any pre-existing consent records
UPDATE contact_consents cc
SET assistance_request_id = cr.assistance_request_id,
    donor_id = cr.donor_id
FROM contact_requests cr
WHERE cr.id = cc.contact_request_id
  AND (cc.assistance_request_id IS NULL OR cc.donor_id IS NULL);

CREATE INDEX IF NOT EXISTS idx_contact_consents_helper_request
    ON contact_consents (donor_id, assistance_request_id, consent_status);

CREATE INDEX IF NOT EXISTS idx_contact_consents_beneficiary
    ON contact_consents (beneficiary_id, consent_status);

-- ============================================================================
-- ROLLBACK GUIDANCE (manual execution only, if ever required):
--
--   BEGIN;
--   DROP INDEX IF EXISTS idx_contact_consents_beneficiary;
--   DROP INDEX IF EXISTS idx_contact_consents_helper_request;
--   ALTER TABLE contact_consents DROP COLUMN IF EXISTS shared_methods;
--   ALTER TABLE contact_consents DROP COLUMN IF EXISTS donor_id;
--   ALTER TABLE contact_consents DROP COLUMN IF EXISTS assistance_request_id;
--   DROP INDEX IF EXISTS idx_request_contact_prefs_beneficiary;
--   DROP TABLE IF EXISTS request_contact_preferences;
--   DELETE FROM schema_migrations WHERE version = '003_contact_preferences_and_consent.sql';
--   COMMIT;
-- ============================================================================
