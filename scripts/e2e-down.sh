#!/bin/bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
SECRETS_DIR="${REPO_ROOT}/infra/secrets"
COMPOSE_FILE="${REPO_ROOT}/infra/docker-compose.yml"
PID_FILE="${SECRETS_DIR}/.e2e-pids"

if [[ -f "${PID_FILE}" ]]; then
  # shellcheck disable=SC1090
  source "${PID_FILE}" || true
  [[ -n "${BACKEND_PID:-}" ]] && kill "${BACKEND_PID}" >/dev/null 2>&1 || true
  [[ -n "${FRONTEND_PID:-}" ]] && kill "${FRONTEND_PID}" >/dev/null 2>&1 || true
  rm -f "${PID_FILE}"
fi

docker compose -f "${COMPOSE_FILE}" down -v >/dev/null 2>&1 || true
echo "CinePulse E2E stack stopped."
