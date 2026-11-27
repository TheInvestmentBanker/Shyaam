# Shyaam Administration Console (`admin-web/`)

Standalone **Next.js App Router + TypeScript + Material UI** administration console built with a **Backend-for-Frontend (BFF)** architecture for the Shyaam Social Assistance Platform.

## Architecture & Security Model

- **Zero Browser Token Exposure:** The browser never receives or stores backend JWT access tokens or refresh tokens.
- **AES-256-GCM Sealed `HttpOnly` Sessions:** Upon login (`POST /api/auth/login`), the Next.js server authenticates against the Express backend (`POST /v1/auth/login`), verifies `user.isAdmin === true` and `user.accountStatus === 'ACTIVE'`, and seals `{ accessToken, refreshToken, user }` inside an AES-256-GCM encrypted `HttpOnly`, `SameSite=Lax` cookie (`shyaam_admin_session`).
- **Automatic Refresh Rotation:** When an access token is within 60 seconds of expiry (or receives a `401`), the BFF transparently invokes `POST /v1/auth/refresh`, rotates the sealed session cookie, and retries the backend call.
- **Non-Admin Rejection:** If a standard user signs in through `/login`, the BFF immediately revokes their refresh token via `POST /v1/auth/logout` and returns `403 ADMIN_REQUIRED`.
- **Private Bill Image Proxy:** Bill attachments are streamed server-side via `GET /api/admin/requests/[id]/images/[imageId]` with `Cache-Control: private, no-store` and `X-Content-Type-Options: nosniff`.
- **CSRF & Security Headers:** Mutating BFF routes (`POST`/`PATCH`) verify `Sec-Fetch-Site` and `Origin`/`Referer` host match. `next.config.ts` sets `X-Frame-Options: DENY`, `Content-Security-Policy`, `Referrer-Policy`, and `Permissions-Policy`.

## Features Included

1. **Overview Dashboard (`/dashboard`)** — Live telemetry KPIs, backend health status, pending moderation preview, open safety reports preview, and recent audit events.
2. **Request Moderation Queue (`/requests`)** — Status/category/urgency filtering, search, unmasked bill reference review, multi-image private bill viewer with zoom, `APPROVED` / `NEEDS_CHANGES` / `REJECTED` / `PENDING_REVIEW` decisions, and moderation history timeline.
3. **Safety Reports (`/reports`)** — Status and category filtering, deep links to reported users and linked assistance requests, `INVESTIGATING` / `RESOLVED` / `DISMISSED` workflows with confirmation dialogs.
4. **Users Directory (`/users`)** — Searchable directory, role badges, and `ACTIVE` / `SUSPENDED` moderation with self-suspension guard.
5. **Immutable Audit Logs (`/audit-logs`)** — Append-only audit event ledger with actor/target filtering, expandable JSON metadata, and client-side JSON export.
6. **Remote Ad Feature Flags (`/ad-config`)** — Kill switches (`liveAdsEnabled`, `rewardedUrgencyBoostEnabled`, per-format toggles) with confirmation gates and read-only frequency cap inspection.

## Local Development

1. Start the Shyaam Express API (`backend/`) on `http://127.0.0.1:4000` (with PostgreSQL running and migrated).
2. Configure `admin-web/.env.local`:
   ```bash
   cp .env.example .env.local
   ```
   Edit `.env.local` if your backend runs on a different URL or port.
3. Install dependencies and start the dev server:
   ```bash
   cd admin-web
   npm install
   npm run dev
   ```
4. Open `http://localhost:3001/login` and sign in with a database-promoted administrator account (`is_admin = TRUE`).

## Quality Commands

```bash
npm run lint
npm run typecheck
npm test
npm run build
```
