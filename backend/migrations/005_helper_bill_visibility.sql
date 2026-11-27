-- ============================================================================
-- Shyaam Production PostgreSQL Schema — Migration 005
-- Adds beneficiary-controlled helper bill visibility preference per assistance
-- request, strictly separate from helper contact-sharing consent and
-- private contact preferences.
--
-- IMPORTANT: Review carefully before executing against Neon PostgreSQL.
-- Do NOT execute automatically; apply via `npm --prefix backend run migrate`
-- only after explicit approval using DIRECT_DATABASE_URL.
-- ============================================================================

-- 1. Add beneficiary-controlled bill visibility preference on assistance_requests.
--    Default is strictly FALSE (private to beneficiary & moderators) so existing
--    and newly created requests preserve explicit privacy until enabled.
ALTER TABLE assistance_requests
    ADD COLUMN IF NOT EXISTS helper_bill_visibility BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE assistance_requests
    ADD COLUMN IF NOT EXISTS helper_bill_visibility_updated_at TIMESTAMPTZ;

ALTER TABLE assistance_requests
    DROP CONSTRAINT IF EXISTS assistance_requests_helper_bill_visibility_check;
ALTER TABLE assistance_requests
    ADD CONSTRAINT assistance_requests_helper_bill_visibility_check
        CHECK (helper_bill_visibility IN (TRUE, FALSE));

-- 2. Index supporting authorized helper visibility and moderation checks
CREATE INDEX IF NOT EXISTS idx_requests_helper_bill_visibility
    ON assistance_requests (helper_bill_visibility, moderation_status, assistance_status);

-- ============================================================================
-- ROLLBACK GUIDANCE (manual execution only, if ever required):
--
--   BEGIN;
--   DROP INDEX IF EXISTS idx_requests_helper_bill_visibility;
--   ALTER TABLE assistance_requests DROP CONSTRAINT IF EXISTS assistance_requests_helper_bill_visibility_check;
--   ALTER TABLE assistance_requests DROP COLUMN IF EXISTS helper_bill_visibility_updated_at;
--   ALTER TABLE assistance_requests DROP COLUMN IF EXISTS helper_bill_visibility;
--   DELETE FROM schema_migrations WHERE version = '005_helper_bill_visibility.sql';
--   COMMIT;
-- ============================================================================
