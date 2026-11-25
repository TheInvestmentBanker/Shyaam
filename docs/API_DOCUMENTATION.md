# Shyaam Production REST API Documentation (v1)

Base URL (Production): `https://api.<your-domain>/v1`
Content-Type: `application/json` (except `POST /v1/requests/:id/documents` which uses `multipart/form-data`)

## Authentication
- Bearer JWT Access Token (`Authorization: Bearer <accessToken>`), default expiry 15 minutes.
- Rotating Refresh Token (`POST /v1/auth/refresh`), SHA-256 hashed in PostgreSQL `refresh_tokens` table with reuse detection and revocation.
- Password hashing: Argon2id (`argon2` native module, with built-in Node.js `crypto.scrypt` fallback if native bindings are absent).

## Endpoints

### Health
- `GET /health` — Public health check (`{ "status": "ok", "database": "ok" }`).

### Auth (`/v1/auth`)
- `POST /v1/auth/register` — Creates a unified community account (`DONOR` + `BENEFICIARY` roles). Requires `fullName`, `email`, `password` (≥8 chars), `city`, `state`, `acceptedTerms: true`.
- `POST /v1/auth/login` — Authenticates active account, returns `{ accessToken, refreshToken, user }`.
- `POST /v1/auth/refresh` — Rotates refresh token and returns fresh token pair.
- `POST /v1/auth/logout` — Revokes current refresh token.
- `GET /v1/auth/me` *(Auth)* — Returns authenticated user profile.
- `PATCH /v1/auth/me` *(Auth)* — Updates `fullName`, `displayName`, `mobileNumber`, `city`, `state`, `publicVisibility`, `recognitionPreference`, `fcmToken`.
- `POST /v1/auth/change-password` *(Auth)* — Verifies `currentPassword`, stores new hash, revokes existing refresh sessions.
- `POST /v1/auth/forgot-password` — Generates time-limited password reset token (returns generic confirmation message to prevent account enumeration).
- `POST /v1/auth/reset-password` — Consumes single-use reset token and sets new password.
- `DELETE /v1/auth/me` *(Auth)* — Permanently deactivates account, anonymizes PII, revokes tokens, and closes open requests.

### Assistance Requests (`/v1/requests`)
- `GET /v1/requests` — Public discovery feed ranked server-side by Urgency Tier (`CRITICAL` → `URGENT` → `UPCOMING` → `NORMAL`), active SSV boost within tier, urgency score, and due date. Query filters: `category`, `state`, `city`, `urgencyTier`, `search`, `limit`, `offset`. Never returns private phone/email/document paths.
- `GET /v1/requests/mine` *(Auth)* — Lists authenticated user's own requests across all statuses.
- `GET /v1/requests/:id` — Returns single request details (respecting beneficiary `publicVisibility`).
- `POST /v1/requests` *(Auth)* — Submits a bill assistance request; server computes authoritative `urgencyTier` and `urgencyScore`.
- `PATCH /v1/requests/:id/status` *(Auth, Owner)* — Allows beneficiary to mark own request `CLOSED` or `WITHDRAWN`.
- `POST /v1/requests/:id/documents` *(Auth, Owner, `multipart/form-data`, field `document`)* — Uploads PDF/JPEG/PNG/WebP ≤ 5 MB. Validated via magic bytes + SHA-256 checksum; stored privately outside web root.
- `GET /v1/requests/:id/documents/:docId` *(Auth, Owner or Admin or Mutually Consented Donor)* — Streams private document bytes with `Content-Disposition: attachment` and `X-Content-Type-Options: nosniff`.
- `GET /v1/requests/:id/boost-eligibility` *(Auth, Owner)* — Evaluates whether the request qualifies for an optional 10-minute Rewarded Urgency Boost (checks remote flag, urgency tier, single-boost-per-request limit, and 240-min user cooldown).

### Contact Requests & Consent (`/v1/contacts`)
- `GET /v1/contacts` *(Auth)* — Lists contact requests sent or received by authenticated user.
- `POST /v1/contacts` *(Auth)* — Donor sends help offer (`assistanceRequestId`, `introductionMessage`).
- `POST /v1/contacts/:id/accept` *(Auth, Beneficiary)* — Grants explicit contact consent with `allowedChannels` (`WHATSAPP`, `PHONE_CALL`, `EMAIL`, `OTHER`) and `sharedContactDetail`.
- `POST /v1/contacts/:id/reject` *(Auth, Beneficiary)* — Declines contact request.
- `POST /v1/contacts/:id/cancel` *(Auth, Donor)* — Cancels pending contact offer.
- `POST /v1/contacts/:id/revoke` *(Auth, Beneficiary)* — Revokes previously granted contact consent immediately.

### Direct Assistance Confirmation (`/v1/assistance`)
- `GET /v1/assistance` *(Auth)* — Lists assistance settlement records involving authenticated user.
- `POST /v1/assistance` *(Auth, Donor)* — Reports direct payment to official institution (`assistanceRequestId`, `reportedAmount`, optional `evidenceReference`).
- `POST /v1/assistance/:id/confirm` *(Auth, Beneficiary)* — Mutually confirms (`MUTUALLY_CONFIRMED`) or disputes (`DISPUTED`) the settlement. Only `MUTUALLY_CONFIRMED` and `DOCUMENTED_SETTLEMENT` records count on leaderboards.

### Community Leaderboard & Hall of Fame (`/v1/leaderboard`)
- `GET /v1/leaderboard` — Query params: `scope` (`National`, `State`, `City`), `location`, `category`, `period` (`All time`, `This month`, `This week`, `Today`). Enforces donor anonymity (`ANONYMOUS`) and `OPT_OUT` preferences server-side.
- `GET /v1/leaderboard/hall-of-fame` — Computes real Hall of Fame cards strictly from mutually confirmed records.
- `GET /v1/leaderboard/achievements/me` *(Auth)* — Returns authenticated donor's earned recognition badges.

### Notifications (`/v1/notifications`)
- `GET /v1/notifications` *(Auth)* — Returns user's notifications.
- `PATCH /v1/notifications/:id/read` *(Auth)* — Marks notification read.
- `POST /v1/notifications/read-all` *(Auth)* — Marks all user notifications read.

### Safety Reports (`/v1/reports`)
- `POST /v1/reports` *(Auth)* — Files an abuse/fraud report (`reportedUserId`, `requestId`, `reportCategory`, `description`).

### Advertising Config & AdMob SSV (`/v1/ads`)
- `GET /v1/ads/config` — Public remote ad feature flags & frequency caps (`liveAdsEnabled: false`, `rewardedUrgencyBoostEnabled: false` by default).
- `GET /v1/ads/ssv/callback` — Google AdMob Server-Side Verification callback. Verifies ECDSA-SHA256 signature against official Google verifier public keys (`https://www.gstatic.com/admob/reward/verifier-keys.json`), enforces `transaction_id` replay protection, validates `user_id` & `custom_data` (`requestId`), and activates a single 10-minute boost within the request's urgency tier.

### Administration (`/v1/admin`)
All endpoints require `Authorization: Bearer <token>` AND live database verification that the user holds `ADMIN` role and `ACTIVE` status:
- `GET /v1/admin/overview` — Live aggregate counts.
- `GET /v1/admin/users` / `PATCH /v1/admin/users/:id/status` — User directory and `ACTIVE`/`SUSPENDED` moderation.
- `GET /v1/admin/requests` / `PATCH /v1/admin/requests/:id/verification` — Request verification queue (`VERIFIED`, `REJECTED`, `UNDER_REVIEW`).
- `GET /v1/admin/reports` / `PATCH /v1/admin/reports/:id` — Safety report review queue.
- `GET /v1/admin/audit-logs` — Immutable security & moderation audit trail.
- `PATCH /v1/admin/ads-config` — Updates remote feature flags (`liveAdsEnabled`, `rewardedUrgencyBoostEnabled`, per-format flags, cooldowns).

## Error Format
```json
{
  "error": {
    "code": "VALIDATION_ERROR",
    "message": "Human-readable explanation",
    "details": []
  }
}
```
