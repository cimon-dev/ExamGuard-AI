#!/usr/bin/env bash
set -euo pipefail

# ExamGuard AI — Initial Let's Encrypt TLS Provisioning via Certbot
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
ENV_FILE="${1:-${ROOT_DIR}/.env.prod}"

if [[ ! -f "${ENV_FILE}" ]]; then
  echo "[ERROR] Missing ${ENV_FILE}" >&2
  exit 1
fi

set -a
source "${ENV_FILE}"
set +a

: "${DOMAIN:?DOMAIN must be set in ${ENV_FILE}}"
: "${CERTBOT_EMAIL:?CERTBOT_EMAIL must be set in ${ENV_FILE}}"

cd "${ROOT_DIR}"

echo "[1/3] Requesting Let's Encrypt certificate for ${DOMAIN}..."
docker run --rm \
  -p 80:80 \
  -v examguard-ai-prod_certbot_conf:/etc/letsencrypt \
  -v examguard-ai-prod_certbot_www:/var/www/certbot \
  certbot/certbot certonly --standalone \
  --non-interactive --agree-tos \
  --email "${CERTBOT_EMAIL}" \
  --cert-name examguard \
  -d "${DOMAIN}"

echo "[2/3] Reloading Nginx with TLS certificate..."
docker compose --env-file "${ENV_FILE}" -f docker-compose.prod.yml up -d nginx
docker compose --env-file "${ENV_FILE}" -f docker-compose.prod.yml exec -T nginx nginx -s reload

echo "[3/3] Certificate installed for ${DOMAIN}. Configure cron to run 'certbot renew' twice daily."

