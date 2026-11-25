-- ============================================================================
-- Shyaam Production PostgreSQL Schema — Migration 002
-- Adds explicit human moderation workflow, decision audit trail, request
-- idempotency keys, and multi-image (up to 7 JPEG/PNG/WebP) bill attachments.
-- Repeatable / idempotent migration safe to execute via backend/src/db/migrate.js.
-- ============================================================================

-- 1. Human Moderation Workflow & Idempotency Columns on assistance_requests
ALTER TABLE assistance_requests
    ADD COLUMN IF NOT EXISTS moderation_status TEXT NOT NULL DEFAULT 'PENDING_REVIEW'
        CHECK (moderation_status IN ('PENDING_REVIEW', 'APPROVED', 'REJECTED', 'NEEDS_CHANGES'));

ALTER TABLE assistance_requests
    ADD COLUMN IF NOT EXISTS moderation_note TEXT;

ALTER TABLE assistance_requests
    ADD COLUMN IF NOT EXISTS moderated_by UUID REFERENCES users(id) ON DELETE SET NULL;

ALTER TABLE assistance_requests
    ADD COLUMN IF NOT EXISTS moderated_at TIMESTAMPTZ;

ALTER TABLE assistance_requests
    ADD COLUMN IF NOT EXISTS idempotency_key TEXT;

-- Backfill moderation_status safely for any pre-existing records from Migration 001
UPDATE assistance_requests
SET moderation_status = CASE
    WHEN verification_status IN ('VERIFIED', 'DOCUMENT_MATCHED') THEN 'APPROVED'
    WHEN verification_status = 'REJECTED' OR assistance_status = 'REJECTED' THEN 'REJECTED'
    ELSE 'PENDING_REVIEW'
END
WHERE moderation_status = 'PENDING_REVIEW'
  AND (verification_status IN ('VERIFIED', 'DOCUMENT_MATCHED', 'REJECTED') OR assistance_status = 'REJECTED');

-- Safe retry / duplicate submission protection per user via Idempotency-Key header
CREATE UNIQUE INDEX IF NOT EXISTS idx_requests_user_idempotency
    ON assistance_requests (beneficiary_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

-- Fast public discovery query index (strictly APPROVED requests only)
CREATE INDEX IF NOT EXISTS idx_requests_public_approved
    ON assistance_requests (moderation_status, assistance_status, urgency_tier, urgency_score DESC, due_date ASC);

CREATE INDEX IF NOT EXISTS idx_requests_moderation_queue
    ON assistance_requests (moderation_status, created_at ASC);

-- 2. Multi-Image Bill Attachments (up to 7 private JPEG/PNG/WebP images per request)
ALTER TABLE documents
    ADD COLUMN IF NOT EXISTS request_id UUID REFERENCES assistance_requests(id) ON DELETE CASCADE;

ALTER TABLE documents
    ADD COLUMN IF NOT EXISTS sort_order INTEGER NOT NULL DEFAULT 0;

-- Backfill request_id on any existing documents referenced by assistance_requests.document_id
UPDATE documents d
SET request_id = ar.id
FROM assistance_requests ar
WHERE ar.document_id = d.id
  AND d.request_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_documents_request
    ON documents (request_id, sort_order ASC, created_at ASC);

-- 3. Explicit Human Moderation Decision History (Immutable Audit Record)
CREATE TABLE IF NOT EXISTS request_moderation_decisions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    request_id UUID NOT NULL REFERENCES assistance_requests(id) ON DELETE CASCADE,
    admin_id UUID REFERENCES users(id) ON DELETE SET NULL,
    previous_status TEXT NOT NULL
        CHECK (previous_status IN ('PENDING_REVIEW', 'APPROVED', 'REJECTED', 'NEEDS_CHANGES')),
    decision TEXT NOT NULL
        CHECK (decision IN ('PENDING_REVIEW', 'APPROVED', 'REJECTED', 'NEEDS_CHANGES')),
    note TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_moderation_decisions_request
    ON request_moderation_decisions (request_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_moderation_decisions_admin
    ON request_moderation_decisions (admin_id, created_at DESC);
