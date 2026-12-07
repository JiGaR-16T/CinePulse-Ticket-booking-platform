#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INFRA_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
COMPOSE_FILE="${INFRA_DIR}/docker-compose.yml"
BACKUPS_DIR="${INFRA_DIR}/backups"

mkdir -p "${BACKUPS_DIR}"

DATABASE="${2:-cinepulse_db}"
STAMP="$(date +%Y%m%d-%H%M%S)"
OUTPUT_FILE="${1:-${BACKUPS_DIR}/cinepulse-${DATABASE}-${STAMP}.dump}"

echo "Backing up database '${DATABASE}' to ${OUTPUT_FILE}..."
docker compose -f "${COMPOSE_FILE}" exec -T postgres \
  sh -c "PGPASSWORD=\$(tr -d '\r\n' < /run/secrets/postgres_password) pg_dump -U postgres -Fc -d '${DATABASE}'" > "${OUTPUT_FILE}"

echo "Backup complete: ${OUTPUT_FILE} ($(wc -c < "${OUTPUT_FILE}") bytes)"
