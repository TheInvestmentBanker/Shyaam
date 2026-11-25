# Shyaam Administration & Moderation Operations Guide

## 1. Bootstrapping the First Administrator Account
No default or hardcoded admin account is ever seeded. To promote your first verified administrator after deployment:

1. Register a normal account through the Shyaam Android app using your official admin email.
2. SSH into your Oracle VPS and promote that specific email via PostgreSQL:
```bash
sudo -u postgres psql -d shyaam -c \
  "UPDATE users SET is_admin = TRUE WHERE LOWER(email) = 'admin@yourdomain.org';"
```
3. Sign out and sign back in on the Android app (or refresh profile) so your JWT includes the updated `ADMIN` role.
4. Profile → **Administration Console** will now appear automatically and authenticate against `/v1/admin/*`.

## 2. Moderation Standard Operating Procedures

### Verifying Assistance Requests
- Open **Administration Console → Requests**.
- Inspect the institution name, bill reference, due date, and attached private bill document (`GET /v1/requests/:id/documents/:docId`).
- Approve genuine bills (`Verify`) or reject altered/non-institutional claims (`Reject`). Every action is written to `audit_logs`.

### Handling Safety & Fraud Reports
- Open **Administration Console → Reports**.
- Immediately investigate reports involving:
  - Advance-fee fraud or personal cash demands
  - Money-mule recruitment
  - Forged/duplicate institutional bills
  - Harassment or sharing contact details without consent
- Suspend offending accounts from the **Users** tab (suspension immediately blocks authenticated API access on next request and revokes active refresh sessions).
- Mark resolved reports `RESOLVED` once action has been taken.

### Remote Feature Flags & Kill Switches
- Open **Administration Console → Ad Config** to toggle:
  - `Live Production Ad Units` (keep OFF until AdMob app review passes)
  - `Rewarded Urgency Boost (SSV)` (keep OFF until policy review & SSV verification pass)
  - Per-format kill switches for Native, Banner, Interstitial, and App Open ads.

## 3. Audit Log Governance
- The `audit_logs` table is append-only via application routes; there is no delete or edit endpoint.
- Retain daily PostgreSQL backups for at least 30 days to support grievance resolution and compliance audits.
