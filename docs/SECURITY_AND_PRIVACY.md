# Shyaam Security, Privacy & Compliance Architecture

## 1. Non-Custodial Platform Guarantee
- Shyaam never holds, processes, escrows, or routes donor or beneficiary funds.
- Donors settle bills directly on official institutional portals (university, hospital, electricity/water board).
- All leaderboard and recognition metrics are derived exclusively from mutually confirmed or independently documented settlements.

## 2. Authentication & Session Security
- **Password Hashing:** Argon2id (`memoryCost: 65536`, `timeCost: 3`, `parallelism: 1`) with automatic Node.js `crypto.scrypt` fallback.
- **Short-Lived Access JWTs (15 min)** signed with `JWT_ACCESS_SECRET`.
- **Rotating Refresh Tokens (30 days):** Stored strictly as SHA-256 digests in PostgreSQL `refresh_tokens`. Password changes and resets revoke existing refresh tokens and rotate credentials cleanly.
- **Android Token Storage:** Access and refresh tokens are encrypted at rest using Android Keystore AES-256-GCM (`TokenStorage.kt`) with `android:allowBackup="false"`, plus explicit exclusions for databases, shared preferences, and DataStore in `backup_rules.xml` and `data_extraction_rules.xml`.
- **No Hardcoded Credentials:** Zero demo accounts, zero test passwords, and zero client-side role switchers exist in the codebase.

## 3. Role-Based Access Control (RBAC) & Human Moderation Gate
- Every new user registers into a unified community account (`DONOR` + `BENEFICIARY`).
- `ADMIN` privileges cannot be self-assigned via registration or profile updates.
- Every `/v1/admin/*` request verifies both JWT signature and live PostgreSQL user status + `ADMIN` role membership (`requireAdmin` middleware).
- **Mandatory Pre-Publication Human Moderation:**
  - Newly submitted assistance requests always enter `moderation_status = 'PENDING_REVIEW'` (`assistance_status = 'UNDER_REVIEW'`) and are hidden from public discovery and contact offers.
  - Only requests explicitly set to `moderation_status = 'APPROVED'` by a server-verified moderator appear in `GET /v1/requests` or accept donor contact requests (`POST /v1/contacts`).
  - Moderators can set `APPROVED`, `NEEDS_CHANGES`, `REJECTED`, or `PENDING_REVIEW` with an explanatory note recorded in `request_moderation_decisions` and `audit_events`.
  - Material edits or newly uploaded bill images on an already-approved request automatically return it to `PENDING_REVIEW`.

## 4. Private Bill Image Security & Limitations
- **Zero-Permission Android Photo Picker:** Uses `ActivityResultContracts.PickMultipleVisualMedia(7)` with `PickVisualMedia.ImageOnly`. No broad storage permissions (`READ_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`) are declared or requested.
- **Strict Bill-Image-Only Validation:**
  - Client (`DocumentUploadHelper.kt`) and server (`storageService.js`) both inspect file magic bytes/headers and accept **only** genuine JPEG, PNG, and WebP images.
  - **Max 7 images per request**, **max 5 MB per image**. Videos (MP4/MOV/etc.), PDFs, executables, and spoofed files are strictly rejected.
  - Request creation supports `Idempotency-Key` so unstable mobile retries never duplicate submissions, alongside per-IP and per-account rate limiting on request submission and image upload endpoints.
- **Owner- & Moderator-Only Private Access:**
  - Original bill images are accessible **only** to the request owner and server-verified administrators via authenticated endpoints (`GET /v1/requests/:id/images/:imageId`) returning `X-Content-Type-Options: nosniff` and `Cache-Control: private, no-store`.
  - Storage keys and filesystem paths are never exposed in API responses.
  - Donors cannot download original unredacted bill images. If donor-visible bill previews are introduced later, a separate redacted/watermarked preview pipeline must be implemented rather than exposing originals.
- **Pre-Production Storage Notice:** Local private filesystem storage (`STORAGE_PROVIDER=local_private`) is suitable only for single-node development/testing and is **not** durable or horizontally scalable production storage for ephemeral cloud containers. Persistent volume mounting or private object storage must be planned before public launch.

## 5. Privacy & Data Protection Safeguards
- **Zero Public PII Disclosure:** Public discovery feeds mask bill references and never expose phone numbers, emails, residential addresses, moderation notes, or image storage paths.
- **Explicit Consent & Revocation:** Contact channels (`WHATSAPP`, `PHONE_CALL`, `EMAIL`) and shared contact details are revealed only after explicit beneficiary acceptance and can be revoked immediately (`POST /v1/contacts/:id/revoke`).
- **Right to Erasure:** Users can permanently deactivate and anonymize their account directly inside Profile → Account Security → Delete Account (`DELETE /v1/auth/me`).
- **PII Redaction in Logs:** Pino HTTP logger redacts `authorization`, `password`, `mobileNumber`, `sharedContactDetail`, `refreshToken`, and `fcmToken`.
- **Ad Consent (Google UMP):** `AdConsentManager` collects user privacy choices before initializing Mobile Ads and exposes privacy options when required by region.

## 6. AdMob SSV Anti-Fraud Protection
- Rewarded Urgency Boosts are never granted on client trust alone.
- `GET /v1/ads/ssv/callback` verifies Google's ECDSA-SHA256 signature against official verifier keys, matches the configured ad unit ID, checks `transaction_id` uniqueness to prevent replay, verifies request `moderation_status === 'APPROVED'` and urgency eligibility, enforces one boost per request, and enforces a 240-minute per-user cooldown.
