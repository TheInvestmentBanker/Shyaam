-- ============================================================================
-- Shyaam Production PostgreSQL Schema — Migration 006
-- Adds granular server-enforced administrator roles, internal operations
-- threshold defaults, and audit event indexing for Phase 4 Admin & Ops Centre.
--
-- IMPORTANT: Review carefully before executing against Neon PostgreSQL.
-- Do NOT execute automatically; apply via `npm --prefix backend run migrate`
-- only after explicit approval using DIRECT_DATABASE_URL.
-- ============================================================================

-- 1. Granular Administrator Roles on users
--    Existing `is_admin = TRUE` accounts with `admin_role IS NULL` resolve to
--    'SUPER_ADMIN' at runtime so existing Super Admin access is never disrupted.
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS admin_role TEXT;

ALTER TABLE users
    DROP CONSTRAINT IF EXISTS users_admin_role_check;
ALTER TABLE users
    ADD CONSTRAINT users_admin_role_check
        CHECK (
            admin_role IS NULL
            OR admin_role IN ('SUPER_ADMIN', 'MODERATOR', 'OPERATIONS', 'DEVELOPER')
        );

CREATE INDEX IF NOT EXISTS idx_users_admin_role
    ON users (is_admin, admin_role)
    WHERE is_admin = TRUE;

-- 2. Audit Log Index for Ad Config History, Security & Operations Queries
CREATE INDEX IF NOT EXISTS idx_audit_events_type_time
    ON audit_events (event_type, created_at DESC);

-- 3. Default Internal Operational Warning Thresholds in remote_config
INSERT INTO remote_config (key, value)
VALUES (
    'ops_thresholds',
    '{
      "pendingModerationWarning": 15,
      "openReportsWarning": 10,
      "storageUsedMbWarning": 2048,
      "storageObjectsWarning": 2500,
      "monthlyBandwidthMbWarning": 10240
    }'::jsonb
)
ON CONFLICT (key) DO NOTHING;

-- ============================================================================
-- ROLLBACK GUIDANCE (manual execution only, if ever required):
--
--   BEGIN;
--   DELETE FROM remote_config WHERE key = 'ops_thresholds';
--   DROP INDEX IF EXISTS idx_audit_events_type_time;
--   DROP INDEX IF EXISTS idx_users_admin_role;
--   ALTER TABLE users DROP CONSTRAINT IF EXISTS users_admin_role_check;
--   ALTER TABLE users DROP COLUMN IF EXISTS admin_role;
--   DELETE FROM schema_migrations WHERE version = '006_admin_ops_centre.sql';
--   COMMIT;
-- ============================================================================
