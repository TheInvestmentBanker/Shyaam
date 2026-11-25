# Shyaam — Tomorrow's Backend Integration & Deployment Checklist

**Application:** Shyaam – Bill Assistance (`com.aistudio.shyaam.cvyu`)  
**Publisher:** Dancing Gamma Labs (`dancinggammalabs@gmail.com`)

This checklist covers the exact steps to connect, migrate, and verify the backend and Android app tomorrow. Do not enable live production ads or public Play distribution until every blocking item below is completed.

---

## 1. Environment & PostgreSQL Setup
1. Provision PostgreSQL 15+ and create a dedicated application database and least-privilege role.
2. Copy `backend/.env.example` to `backend/.env` and set real secrets:
   - `NODE_ENV=production`
   - `DATABASE_URL` (SSL-enabled PostgreSQL connection string)
   - `JWT_ACCESS_SECRET` (minimum 32 random bytes, e.g. `openssl rand -base64 48`)
   - `JWT_REFRESH_SECRET` (separate 32+ random bytes)
   - `ALLOWED_ORIGINS` (strict allowlist for any admin web origins; mobile clients work without browser CORS)
   - `MAX_UPLOAD_MB=5` and `MAX_IMAGES_PER_REQUEST=7`
   - `ADMOB_SKIP_SSV_SIGNATURE_IN_TEST=false`
3. Install backend dependencies inside `backend/`:
   ```bash
   cd backend && npm ci --omit=dev
   ```
4. Apply PostgreSQL migrations in order (idempotent):
   ```bash
   npm run migrate
   ```
   Verify both `001_initial_schema.sql` and `002_moderation_and_multi_images.sql` are recorded in `schema_migrations`.

---

## 2. Bootstrap First Human Moderator / Admin Account
1. Register your initial administrator account via `POST /v1/auth/register` (it will start as standard `DONOR` + `BENEFICIARY`).
2. Promote that single account in PostgreSQL via a direct admin SQL command (never via client API):
   ```sql
   UPDATE users
   SET roles = ARRAY['DONOR','BENEFICIARY','ADMIN']
   WHERE email = '<your-admin-email>';
   ```
3. Confirm non-admin users receive `403 FORBIDDEN` on `/v1/admin/*`.

---

## 3. Storage & Public Preview Blockers (Plan Before Public Launch)
- **Non-Persistent Local Filesystem Warning:** `STORAGE_PROVIDER=local_private` writes uploaded bill images to local disk (`UPLOAD_DIR`). Ephemeral cloud containers lose local disk files on redeploy/restart and cannot share files across multiple instances. Before public launch, either mount a backed-up persistent volume on a single VPS (`chmod 700`) or migrate `storageService.js` to private object storage.
- **Redacted Public Preview Design Requirement:** Original uploaded bill images are strictly private to the beneficiary and moderators (`GET /v1/requests/:id/images/:imageId`). Never open raw originals to donors. If donor-visible bill previews are desired in a future phase, design a separate redacted/watermarked preview pipeline.

---

## 4. HTTPS Domain & Android API URL Wiring
1. Terminate TLS (HTTPS) in front of the Node.js server (e.g., Nginx/Caddy + Let's Encrypt) and verify `GET https://api.<your-domain>/health` returns `{ "status": "ok", "database": "connected" }`.
2. Verify `app/build.gradle.kts`:
   - Debug build uses `http://10.0.2.2:4000/v1/` (Android Emulator loopback to local Node.js backend).
   - Release build placeholder is `https://api.shyaam.org/v1/` — update to your final HTTPS API domain before building a release bundle.
   - Do **not** modify `signingConfigs` or `signingConfig` assignments in `app/build.gradle.kts`.

---

## 5. End-to-End Integration Verification Sequence
Run these live checks once PostgreSQL and the Node.js API are running:
1. **Auth & Session Rotation:** Register user A & user B → login → verify JWT access → refresh token rotation → password change revokes prior refresh token → forgot/reset password flow.
2. **Idempotent Submission & Moderation Gate:**
   - User A submits a request with an `Idempotency-Key` header and retries the exact same request → verify only **one** DB row is created.
   - Attach 1–7 JPEG/PNG/WebP images (each ≤ 5 MB) via `POST /v1/requests/:id/images`; verify PDFs, videos, >5 MB files, and an 8th image are rejected (`400`/`413`).
   - Verify the new request is `PENDING_REVIEW` and does **not** appear in public `GET /v1/requests`, and User B gets `404` on `GET /v1/requests/:id` and `POST /v1/contacts`.
3. **Human Moderation Workflow:**
   - Admin opens Administration Console → Requests → inspects private bill images → tests `NEEDS_CHANGES` (with note) → verifies User A sees feedback in Activity → My Requests → Admin approves (`APPROVED`) → request now appears in Home & Discover.
   - Verify User B still receives `403 FORBIDDEN` when attempting to download User A's private bill images.
4. **Consented Contact & Settlement:**
   - User B sends Help Offer → User A accepts with chosen channel + shared contact detail → verify User B sees shared contact detail in Activity → User A tests `Revoke Consent` and confirms access is revoked.
   - User B reports direct settlement → User A confirms (`MUTUALLY_CONFIRMED`) → verify Leaderboard & Hall of Fame update.
5. **AdMob & UMP Pre-Launch Checks:**
   - Keep `USE_TEST_ADS = true`, `liveAdsEnabled = false`, and `rewardedUrgencyBoostEnabled = false` during all integration testing.
   - Configure and publish your **UMP GDPR / US privacy messages** in **AdMob Console → Privacy & messaging** before enabling live ads.
   - Verify Rewarded SSV callback URL (`https://api.<your-domain>/v1/ads/ssv/callback`) inside AdMob Console before ever toggling `rewardedUrgencyBoostEnabled = true`.
