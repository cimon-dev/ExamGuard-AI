#!/usr/bin/env bash
set -euo pipefail

# ExamGuard AI — Zero-Surprise VPS Production Deploy Script
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
ENV_FILE="${1:-${ROOT_DIR}/.env.prod}"

if [[ ! -f "${ENV_FILE}" ]]; then
  echo "[ERROR] Missing ${ENV_FILE}. Copy .env.prod.example to .env.prod and fill all production secrets." >&2
  exit 1
fi

if grep -Eq "REPLACE_WITH_|change_me|change-me" "${ENV_FILE}"; then
  echo "[ERROR] Unreplaced placeholder secret detected in ${ENV_FILE}. Refusing to deploy." >&2
  exit 1
fi

cd "${ROOT_DIR}"

echo "[1/4] Validating docker-compose.prod.yml configuration..."
docker compose --env-file "${ENV_FILE}" -f docker-compose.prod.yml config -q

echo "[2/4] Building production images (api, ai-service, web)..."
docker compose --env-file "${ENV_FILE}" -f docker-compose.prod.yml build --pull

echo "[3/4] Starting production stack..."
docker compose --env-file "${ENV_FILE}" -f docker-compose.prod.yml up -d

echo "[4/4] Waiting for services to report healthy..."
for i in $(seq 1 30); do
  if docker compose --env-file "${ENV_FILE}" -f docker-compose.prod.yml ps | grep -q "(unhealthy)"; then
    echo "[WARN] Detected unhealthy container, checking again (${i}/30)..."
  elif docker compose --env-file "${ENV_FILE}" -f docker-compose.prod.yml exec -T api curl -fsS http://localhost:8080/actuator/health/readiness >/dev/null 2>&1; then
    echo "[OK] ExamGuard AI production stack is UP and READY."
    docker compose --env-file "${ENV_FILE}" -f docker-compose.prod.yml ps
    exit 0
  fi
  sleep 3
done

echo "[ERROR] API did not become ready within timeout. Inspect logs with: docker compose -f docker-compose.prod.yml logs --tail=100 api" >&2
exit 1

