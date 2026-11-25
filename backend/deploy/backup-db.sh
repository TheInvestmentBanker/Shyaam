#!/usr/bin/env bash
set -euo pipefail

# Automated daily PostgreSQL backup script for Oracle Cloud Free Tier VPS
# Retains last 14 daily compressed dumps in /var/backups/shyaam (0700).

BACKUP_DIR="${BACKUP_DIR:-/var/backups/shyaam}"
DB_NAME="${DB_NAME:-shyaam_prod}"
DB_USER="${DB_USER:-shyaam_app}"
RETENTION_DAYS="${RETENTION_DAYS:-14}"
TIMESTAMP="$(date -u +%Y%m%dT%H%M%SZ)"
OUT_FILE="${BACKUP_DIR}/shyaam_${TIMESTAMP}.sql.gz"

mkdir -p "${BACKUP_DIR}"
chmod 700 "${BACKUP_DIR}"

pg_dump --username="${DB_USER}" --format=plain --no-owner --no-privileges "${DB_NAME}" | gzip -9 > "${OUT_FILE}"
chmod 600 "${OUT_FILE}"

# Prune backups older than retention window
find "${BACKUP_DIR}" -type f -name "shyaam_*.sql.gz" -mtime +"${RETENTION_DAYS}" -delete

echo "[$(date -u +%FT%TZ)] Backup complete: ${OUT_FILE}"
