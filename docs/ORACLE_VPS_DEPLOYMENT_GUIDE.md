# Shyaam Oracle Cloud Always Free VPS Deployment Guide

## Month-1 Budget Breakdown (Target ≤ ₹1,000)

| Item | Provider / Tier | Monthly / Initial Cost |
|------|-----------------|------------------------|
| Compute VPS | Oracle Cloud Always Free Ampere A1 (up to 4 OCPU / 24 GB RAM) or E2.1.Micro (1 OCPU / 1 GB RAM) | **₹0** |
| Block Storage | Oracle Cloud Always Free Block Volume (up to 200 GB total) | **₹0** |
| Database | Self-hosted PostgreSQL 16 on VPS | **₹0** |
| Private Bill Document Storage | Local encrypted private volume (`/var/lib/shyaam/uploads`) or Oracle Object Storage Always Free (20 GB) | **₹0** |
| SSL / TLS Certificates | Let's Encrypt + Certbot auto-renewal | **₹0** |
| Push Notifications | Firebase Cloud Messaging (HTTP v1, optional) | **₹0** |
| Domain Name | Standard `.in` or `.org` domain (~₹550–₹850/year) | **~₹650–₹850** (1st year total) |
| **Total Month-1 Outlay** | | **₹650–₹850 (≤ ₹1,000)** |

> Note: Google Play Console has a separate one-time developer registration fee ($25 USD) charged directly by Google when creating a new Play Developer account.

---

## Step-by-Step Deployment

### 1. Provision Oracle Cloud Always Free Ubuntu 24.04 VPS
1. Create an Oracle Cloud Free Tier account (Mumbai `ap-mumbai-1` or Hyderabad `ap-hyderabad-1` region for lowest Indian latency).
2. Create an Ubuntu 24.04 LTS Compute Instance (Ampere A1 2 OCPU / 12 GB RAM recommended, or E2.1.Micro).
3. In your VCN **Security List**, allow ingress TCP ports `22` (SSH, restricted to your IP), `80` (HTTP for Certbot), and `443` (HTTPS).
4. Point an `A` DNS record for `api.<your-domain>` to the instance's Reserved Public IP.

### 2. Upload Backend & Run Automated Provisioning Script
From your local machine:
```bash
scp -r backend ubuntu@<VPS_IP>:/tmp/shyaam-backend
ssh ubuntu@<VPS_IP>
sudo mkdir -p /opt/shyaam && sudo cp -r /tmp/shyaam-backend/* /opt/shyaam/
sudo bash /opt/shyaam/deploy/setup-vps.sh api.<your-domain> admin@<your-domain>
```

The `setup-vps.sh` script installs Node.js 20 LTS, PostgreSQL 16, Nginx, Certbot, and UFW; creates the `shyaam` system user; locks down `/var/lib/shyaam/uploads` (`chmod 700`); configures Nginx reverse proxy (`deploy/nginx-shyaam.conf`); and installs the `shyaam-api` systemd service (`deploy/shyaam-api.service`).

### 3. Configure Secrets (`/opt/shyaam/.env`)
```bash
sudo cp /opt/shyaam/.env.example /opt/shyaam/.env
sudo chmod 600 /opt/shyaam/.env
sudo chown shyaam:shyaam /opt/shyaam/.env
sudo nano /opt/shyaam/.env
```
Generate strong 64-byte secrets:
```bash
node -e "console.log(require('crypto').randomBytes(64).toString('hex'))"
```
Set:
- `DATABASE_URL=postgresql://shyaam_app:<STRONG_PASSWORD>@127.0.0.1:5432/shyaam`
- `JWT_ACCESS_SECRET=<random-64-byte-hex>`
- `JWT_REFRESH_SECRET=<different-random-64-byte-hex>`
- `ADMOB_APP_ID=ca-app-pub-4484848805785455~1948722393`
- `ADMOB_REWARDED_AD_UNIT_ID=ca-app-pub-4484848805785455/7846374342`
- `STORAGE_DRIVER=local_private` and `LOCAL_UPLOAD_DIR=/var/lib/shyaam/uploads`

### 4. Run Database Migrations & Start Service
```bash
cd /opt/shyaam
sudo -u shyaam npm ci --omit=dev
sudo -u shyaam npm run migrate
sudo systemctl enable --now shyaam-api
sudo systemctl status shyaam-api
curl -i https://api.<your-domain>/health
```

### 5. Automated Daily Backups & Restore Drill
Add to root crontab (`sudo crontab -e`):
```cron
30 2 * * * /opt/shyaam/deploy/backup-db.sh >> /var/log/shyaam-backup.log 2>&1
```
Test restoration on a staging database before launch:
```bash
sudo bash /opt/shyaam/deploy/restore-db.sh /var/backups/shyaam/shyaam_<timestamp>.sql.gz
```

### 6. Point Android Release Build to Your Production Domain
In `app/build.gradle.kts` (`buildTypes.release`), update `API_BASE_URL` to your live HTTPS domain:
```kotlin
buildConfigField("String", "API_BASE_URL", "\"https://api.<your-domain>/\"")
```
Never enable HTTP cleartext for production domains — `res/xml/network_security_config.xml` enforces HTTPS globally and permits cleartext strictly for local emulator/localhost development.
