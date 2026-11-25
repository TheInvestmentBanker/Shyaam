#!/usr/bin/env bash
set -euo pipefail

# Shyaam Oracle Cloud Always Free Ubuntu 22.04/24.04 VPS Bootstrap Script
# Run as root or with sudo on a fresh Oracle Cloud Compute instance.

echo "=== 1. System updates & base packages ==="
apt-get update -y
apt-get install -y curl gnupg ca-certificates ufw nginx certbot python3-certbot-nginx postgresql postgresql-contrib fail2ban

echo "=== 2. Install Node.js 20 LTS ==="
if ! command -v node >/dev/null 2>&1; then
  curl -fsSL https://deb.nodesource.com/setup_20.x | bash -
  apt-get install -y nodejs
fi

echo "=== 3. Create dedicated non-root system user & directories ==="
id -u shyaam >/dev/null 2>&1 || useradd --system --shell /usr/sbin/nologin --home-dir /opt/shyaam shyaam
mkdir -p /opt/shyaam /etc/shyaam /var/lib/shyaam/private_uploads /var/backups/shyaam
chown -R shyaam:shyaam /opt/shyaam /var/lib/shyaam/private_uploads
chmod 700 /etc/shyaam /var/lib/shyaam/private_uploads /var/backups/shyaam

echo "=== 4. Configure UFW firewall (SSH, HTTP, HTTPS only; PostgreSQL stays localhost-only) ==="
ufw default deny incoming
ufw default allow outgoing
ufw allow OpenSSH
ufw allow 80/tcp
ufw allow 443/tcp
ufw --force enable

echo "=== 5. Enable PostgreSQL & Nginx ==="
systemctl enable --now postgresql
systemctl enable --now nginx
systemctl enable --now fail2ban

echo "=== Bootstrap Complete ==="
echo "Next steps:"
echo "  1. Create PostgreSQL role & database (see docs/ORACLE_VPS_DEPLOYMENT_GUIDE.md)."
echo "  2. Copy backend files to /opt/shyaam/backend and run 'npm ci --omit=dev'."
echo "  3. Populate /etc/shyaam/shyaam.env (chmod 600, owned by shyaam:shyaam)."
echo "  4. Run 'npm run migrate' to apply 001_initial_schema.sql."
echo "  5. Install systemd unit & Nginx site, then run certbot for HTTPS."
