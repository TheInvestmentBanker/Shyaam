# Deploying Shyaam Admin Web to Vercel

This guide documents how to deploy `admin-web/` to **Vercel** cleanly and securely once approved.

> **Important:** Do not deploy or modify production Render/Neon/Vercel settings without explicit project owner approval.

---

## 1. Prerequisites

1. The Shyaam backend (`backend/`) is live over HTTPS (for example on Render: `https://shyaam-api.onrender.com`), with PostgreSQL migrations applied (`001_initial_schema.sql` and `002_moderation_and_multi_images.sql`).
2. At least one administrator account exists in PostgreSQL (`is_admin = TRUE`, `account_status = 'ACTIVE'`). See `docs/ADMIN_AND_MODERATION.md` for promoting the first admin via SQL.
3. Generate a high-entropy 32+ byte session encryption secret:
   ```bash
   node -e "console.log(require('crypto').randomBytes(32).toString('hex'))"
   ```

---

## 2. Vercel Project Configuration

Create a new Vercel project connected to your repository and configure:

- **Framework Preset:** `Next.js`
- **Root Directory:** `admin-web`
- **Install Command:** `npm ci` (default)
- **Build Command:** `npm run build` (default)
- **Node.js Version:** `22.x`

### Required Environment Variables (Vercel Dashboard → Settings → Environment Variables)

Configure these for **Production** (and Preview if pointing to a staging backend):

| Variable | Visibility | Value / Example |
|---|---|---|
| `BACKEND_API_URL` | Server-only (Secret) | `https://shyaam-api.onrender.com` (no trailing slash) |
| `ADMIN_SESSION_SECRET` | Server-only (Secret) | 64-char hex string from `crypto.randomBytes(32).toString('hex')` |
| `BACKEND_TIMEOUT_MS` | Server-only | `30000` (accommodates Render/Neon cold starts) |
| `NEXT_PUBLIC_APP_NAME` | Public | `Shyaam Admin Console` |

> **Security Rule:** Never prefix `BACKEND_API_URL` or `ADMIN_SESSION_SECRET` with `NEXT_PUBLIC_`. Never store backend JWT secrets in Vercel — the BFF delegates authentication to the Express backend over HTTPS.

---

## 3. Backend (`Render`) Compatibility Check

- Because all browser requests go same-origin to `https://<your-admin>.vercel.app/api/*`, the Next.js BFF calls `BACKEND_API_URL` **server-to-server** (omitting a browser `Origin` header).
- If you ever add direct browser-to-API calls in the future, include `https://<your-admin>.vercel.app` in the backend's `CORS_ORIGINS` environment variable on Render.
- Ensure `backend/` has `TRUST_PROXY=1` on Render so rate limiters and audit IP logging work accurately.

---

## 4. Post-Deployment Verification Checklist

1. Open `https://<your-admin>.vercel.app/api/health` and confirm `{ "status": "ok", "backend": { "reachable": true, "status": "ok", "database": "connected" } }`.
2. Visit `https://<your-admin>.vercel.app/login`:
   - Attempt sign-in with a **non-admin** account → confirm `403` error and no session cookie set.
   - Sign in with a **promoted admin** account → confirm redirect to `/dashboard` and `shyaam_admin_session` cookie has `HttpOnly`, `Secure`, `SameSite=Lax`.
3. Verify `/requests` loads pending requests, bill image previews stream via `/api/admin/requests/:id/images/:imageId` (if storage is enabled), and moderation updates persist in PostgreSQL + `/audit-logs`.
4. Verify `/reports`, `/users`, and `/ad-config` work end-to-end and `Sign out` clears the session cookie and revokes the backend refresh token.
