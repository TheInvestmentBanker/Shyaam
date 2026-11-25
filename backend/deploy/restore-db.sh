#!/usr/bin/env bash
set -euo pipefail

# Restores a compressed PostgreSQL dump produced by backup-db.sh.
# Usage: sudo ./restore-db.sh /var/backups/shyaam/shyaam_20261120T020000Z.sql.gz

if [ $# -lt 1 ]; then
  echo "Usage: $0 <backup_file.sql.gz>" >&2
  exit 1
fi

BACKUP_FILE="$1"
DB_NAME="${DB_NAME:-shyaam_prod}"
DB_USER="${DB_USER:-shyaam_app}"

if [ ! -f "${BACKUP_FILE}" ]; then
  echo "Backup file not found: ${BACKUP_FILE}" >&2
  exit 1
fi

echo "Stopping shyaam-api service..."
systemctl stop shyaam-api || true

echo "Restoring ${BACKUP_FILE} into ${DB_NAME}..."
gunzip -c "${BACKUP_FILE}" | psql --username="${DB_USER}" --dbname="${DB_NAME}" --set ON_ERROR_STOP=on

echo "Starting shyaam-api service..."
systemctl start shyaam-api
echo "Restore complete."
