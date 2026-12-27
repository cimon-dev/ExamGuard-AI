#!/usr/bin/env bash
set -euo pipefail

# ExamGuard AI — PostgreSQL Logical Backup Script (gzip compressed + retention)
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
COMPOSE_FILE="${COMPOSE_FILE:-${ROOT_DIR}/docker-compose.prod.yml}"
ENV_FILE="${ENV_FILE:-${ROOT_DIR}/.env.prod}"
BACKUP_DIR="${BACKUP_DIR:-${ROOT_DIR}/backups/postgres}"
RETENTION_DAYS="${RETENTION_DAYS:-14}"

mkdir -p "${BACKUP_DIR}"
TIMESTAMP="$(date -u +%Y%m%dT%H%M%SZ)"
OUT_FILE="${BACKUP_DIR}/examguard-${TIMESTAMP}.sql.gz"

COMPOSE_ARGS=(-f "${COMPOSE_FILE}")
if [[ -f "${ENV_FILE}" ]]; then
  COMPOSE_ARGS=(--env-file "${ENV_FILE}" "${COMPOSE_ARGS[@]}")
fi

echo "[1/2] Dumping PostgreSQL database to ${OUT_FILE}..."
docker compose "${COMPOSE_ARGS[@]}" exec -T postgres \
  sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --clean --if-exists --no-owner' \
  | gzip -9 > "${OUT_FILE}"

chmod 600 "${OUT_FILE}"
echo "[OK] Backup size: $(du -h "${OUT_FILE}" | cut -f1)"

echo "[2/2] Pruning backups older than ${RETENTION_DAYS} days..."
find "${BACKUP_DIR}" -name "examguard-*.sql.gz" -type f -mtime +"${RETENTION_DAYS}" -delete
echo "[DONE] Backup complete: ${OUT_FILE}"

