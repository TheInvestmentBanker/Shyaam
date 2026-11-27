-- ============================================================================
-- Shyaam Production PostgreSQL Schema — Migration 004
-- Adds Cloudinary authenticated private document storage support, sanitized
-- image variant metadata (master/display/thumbnail), PDF metadata & page-count
-- constraints, and DB-level single-PDF-per-request enforcement.
--
-- IMPORTANT: Review carefully before executing against Neon PostgreSQL.
-- Do NOT execute automatically; apply via `npm --prefix backend run migrate`
-- only after explicit approval using DIRECT_DATABASE_URL.
-- ============================================================================

-- 1. Extend documents.storage_provider CHECK constraint to support 'cloudinary'
--    while preserving all existing 'local_private' and 'oracle_s3' records.
DO $$
DECLARE
    constraint_rec RECORD;
BEGIN
    FOR constraint_rec IN
        SELECT conname
        FROM pg_constraint
        WHERE conrelid = 'documents'::regclass
          AND contype = 'c'
          AND pg_get_constraintdef(oid) ILIKE '%storage_provider%'
    LOOP
        EXECUTE format('ALTER TABLE documents DROP CONSTRAINT IF EXISTS %I', constraint_rec.conname);
    END LOOP;
END $$;

ALTER TABLE documents
    ADD CONSTRAINT documents_storage_provider_check
        CHECK (storage_provider IN ('local_private', 'oracle_s3', 'cloudinary'));

-- 2. Add attachment kind, Cloudinary asset identifiers, and image/PDF metadata columns
ALTER TABLE documents
    ADD COLUMN IF NOT EXISTS attachment_kind TEXT NOT NULL DEFAULT 'IMAGE';

UPDATE documents
SET attachment_kind = CASE
    WHEN LOWER(mime_type) = 'application/pdf' THEN 'PDF'
    ELSE 'IMAGE'
END
WHERE attachment_kind NOT IN ('IMAGE', 'PDF')
   OR (LOWER(mime_type) = 'application/pdf' AND attachment_kind <> 'PDF');

ALTER TABLE documents
    DROP CONSTRAINT IF EXISTS documents_attachment_kind_check;
ALTER TABLE documents
    ADD CONSTRAINT documents_attachment_kind_check
        CHECK (attachment_kind IN ('IMAGE', 'PDF'));

ALTER TABLE documents
    ADD COLUMN IF NOT EXISTS cloudinary_resource_type TEXT;
ALTER TABLE documents
    DROP CONSTRAINT IF EXISTS documents_cloudinary_resource_type_check;
ALTER TABLE documents
    ADD CONSTRAINT documents_cloudinary_resource_type_check
        CHECK (cloudinary_resource_type IS NULL OR cloudinary_resource_type IN ('image', 'raw'));

ALTER TABLE documents
    ADD COLUMN IF NOT EXISTS cloudinary_delivery_type TEXT;
ALTER TABLE documents
    DROP CONSTRAINT IF EXISTS documents_cloudinary_delivery_type_check;
ALTER TABLE documents
    ADD CONSTRAINT documents_cloudinary_delivery_type_check
        CHECK (cloudinary_delivery_type IS NULL OR cloudinary_delivery_type IN ('authenticated', 'private'));

ALTER TABLE documents
    ADD COLUMN IF NOT EXISTS cloudinary_format TEXT;

ALTER TABLE documents
    ADD COLUMN IF NOT EXISTS cloudinary_master_key TEXT;

ALTER TABLE documents
    ADD COLUMN IF NOT EXISTS cloudinary_display_key TEXT;

ALTER TABLE documents
    ADD COLUMN IF NOT EXISTS cloudinary_thumbnail_key TEXT;

ALTER TABLE documents
    ADD COLUMN IF NOT EXISTS pdf_page_count INTEGER;
ALTER TABLE documents
    DROP CONSTRAINT IF EXISTS documents_pdf_page_count_check;
ALTER TABLE documents
    ADD CONSTRAINT documents_pdf_page_count_check
        CHECK (
            (attachment_kind = 'IMAGE' AND pdf_page_count IS NULL)
            OR (attachment_kind = 'PDF' AND pdf_page_count IS NOT NULL AND pdf_page_count >= 1 AND pdf_page_count <= 10)
        );

ALTER TABLE documents
    ADD COLUMN IF NOT EXISTS width INTEGER;
ALTER TABLE documents
    DROP CONSTRAINT IF EXISTS documents_width_check;
ALTER TABLE documents
    ADD CONSTRAINT documents_width_check
        CHECK (width IS NULL OR width > 0);

ALTER TABLE documents
    ADD COLUMN IF NOT EXISTS height INTEGER;
ALTER TABLE documents
    DROP CONSTRAINT IF EXISTS documents_height_check;
ALTER TABLE documents
    ADD CONSTRAINT documents_height_check
        CHECK (height IS NULL OR height > 0);

ALTER TABLE documents
    ADD COLUMN IF NOT EXISTS metadata_stripped BOOLEAN NOT NULL DEFAULT FALSE;

-- 3. Enforce at most 1 PDF attachment per assistance request at the database level
CREATE UNIQUE INDEX IF NOT EXISTS idx_documents_one_pdf_per_request
    ON documents (request_id)
    WHERE request_id IS NOT NULL AND attachment_kind = 'PDF';

-- 4. Indexes for request attachment kind queries and storage provider operations
CREATE INDEX IF NOT EXISTS idx_documents_request_kind
    ON documents (request_id, attachment_kind, sort_order ASC, created_at ASC);

CREATE INDEX IF NOT EXISTS idx_documents_storage_provider
    ON documents (storage_provider);

-- ============================================================================
-- ROLLBACK GUIDANCE (manual execution only, if ever required):
--
--   BEGIN;
--   DROP INDEX IF EXISTS idx_documents_storage_provider;
--   DROP INDEX IF EXISTS idx_documents_request_kind;
--   DROP INDEX IF EXISTS idx_documents_one_pdf_per_request;
--   ALTER TABLE documents DROP CONSTRAINT IF EXISTS documents_metadata_stripped_check;
--   ALTER TABLE documents DROP CONSTRAINT IF EXISTS documents_height_check;
--   ALTER TABLE documents DROP CONSTRAINT IF EXISTS documents_width_check;
--   ALTER TABLE documents DROP CONSTRAINT IF EXISTS documents_pdf_page_count_check;
--   ALTER TABLE documents DROP CONSTRAINT IF EXISTS documents_cloudinary_delivery_type_check;
--   ALTER TABLE documents DROP CONSTRAINT IF EXISTS documents_cloudinary_resource_type_check;
--   ALTER TABLE documents DROP CONSTRAINT IF EXISTS documents_attachment_kind_check;
--   ALTER TABLE documents DROP COLUMN IF EXISTS metadata_stripped;
--   ALTER TABLE documents DROP COLUMN IF EXISTS height;
--   ALTER TABLE documents DROP COLUMN IF EXISTS width;
--   ALTER TABLE documents DROP COLUMN IF EXISTS pdf_page_count;
--   ALTER TABLE documents DROP COLUMN IF EXISTS cloudinary_thumbnail_key;
--   ALTER TABLE documents DROP COLUMN IF EXISTS cloudinary_display_key;
--   ALTER TABLE documents DROP COLUMN IF EXISTS cloudinary_master_key;
--   ALTER TABLE documents DROP COLUMN IF EXISTS cloudinary_format;
--   ALTER TABLE documents DROP COLUMN IF EXISTS cloudinary_delivery_type;
--   ALTER TABLE documents DROP COLUMN IF EXISTS cloudinary_resource_type;
--   ALTER TABLE documents DROP COLUMN IF EXISTS attachment_kind;
--   -- Only restore original storage_provider constraint if no 'cloudinary' rows remain:
--   -- DELETE FROM documents WHERE storage_provider = 'cloudinary';
--   -- ALTER TABLE documents DROP CONSTRAINT IF EXISTS documents_storage_provider_check;
--   -- ALTER TABLE documents ADD CONSTRAINT documents_storage_provider_check
--   --     CHECK (storage_provider IN ('local_private', 'oracle_s3'));
--   DELETE FROM schema_migrations WHERE version = '004_cloudinary_and_pdf_attachments.sql';
--   COMMIT;
-- ============================================================================
