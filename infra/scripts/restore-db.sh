#!/usr/bin/env bash
set -euo pipefail

if [[ $# -lt 1 ]]; then
  echo "Usage: $0 <backup-file.dump> [target-database]" >&2
  exit 1
fi

BACKUP_FILE="$1"
DATABASE="${2:-cinepulse_db}"

if [[ ! -f "${BACKUP_FILE}" ]]; then
  echo "ERROR: Backup file not found: ${BACKUP_FILE}" >&2
  exit 1
fi

if [[ ! "${DATABASE}" =~ ^[a-zA-Z0-9_]+$ ]]; then
  echo "ERROR: Invalid database name '${DATABASE}'." >&2
  exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
COMPOSE_FILE="${SCRIPT_DIR}/../docker-compose.yml"

echo "Restoring '${BACKUP_FILE}' into database '${DATABASE}'..."
set +e
docker compose -f "${COMPOSE_FILE}" exec -T postgres \
  sh -c "PGPASSWORD=\$(tr -d '\r\n' < /run/secrets/postgres_password) pg_restore -U postgres --clean --if-exists --no-owner -d '${DATABASE}'" < "${BACKUP_FILE}"
RESTORE_EXIT=$?
set -e

if [[ "${RESTORE_EXIT}" -gt 1 ]]; then
  echo "ERROR: pg_restore failed with exit code ${RESTORE_EXIT}." >&2
  exit "${RESTORE_EXIT}"
fi

echo "Restore completed into database '${DATABASE}' (pg_restore exit code: ${RESTORE_EXIT})."
