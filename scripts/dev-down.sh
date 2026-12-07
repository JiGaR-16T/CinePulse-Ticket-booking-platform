#!/bin/bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
SECRETS_DIR="${REPO_ROOT}/infra/secrets"
COMPOSE_FILE="${REPO_ROOT}/infra/docker-compose.yml"
PID_FILE="${SECRETS_DIR}/.dev-pids"

if [[ -f "${PID_FILE}" ]]; then
  # shellcheck disable=SC1090
  source "${PID_FILE}" || true
  for pid in "${BACKEND_PID:-}" "${FRONTEND_PID:-}"; do
    if [[ -n "$pid" ]] && kill -0 "$pid" 2>/dev/null; then
      kill "$pid" 2>/dev/null || true
    fi
  done
  rm -f "${PID_FILE}"
fi

docker compose -f "${COMPOSE_FILE}" stop >/dev/null || true
echo "CinePulse dev servers and Docker Compose containers stopped (volumes preserved)."
