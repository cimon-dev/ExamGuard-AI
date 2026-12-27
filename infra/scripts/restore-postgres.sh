#!/usr/bin/env bash
set -euo pipefail

# ExamGuard AI — PostgreSQL Restore Script
if [[ $# -lt 1 ]]; then
  echo "Usage: $0 <path-to-examguard-backup.sql.gz>" >&2
  exit 1
fi

BACKUP_FILE="$1"
if [[ ! -f "${BACKUP_FILE}" ]]; then
  echo "[ERROR] Backup file not found: ${BACKUP_FILE}" >&2
  exit 1
fi

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
COMPOSE_FILE="${COMPOSE_FILE:-${ROOT_DIR}/docker-compose.prod.yml}"
ENV_FILE="${ENV_FILE:-${ROOT_DIR}/.env.prod}"

COMPOSE_ARGS=(-f "${COMPOSE_FILE}")
if [[ -f "${ENV_FILE}" ]]; then
  COMPOSE_ARGS=(--env-file "${ENV_FILE}" "${COMPOSE_ARGS[@]}")
fi

echo "[WARN] Restoring PostgreSQL from ${BACKUP_FILE}..."
gunzip -c "${BACKUP_FILE}" | docker compose "${COMPOSE_ARGS[@]}" exec -T postgres \
  sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"'

echo "[OK] PostgreSQL restore finished cleanly."

