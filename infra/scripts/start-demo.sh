#!/usr/bin/env bash
set -euo pipefail

# Starts the full CinePulse demo stack (postgres, redis, backend, frontend) via Docker Compose --profile full.
# Generates local dev secrets and untracked infra/secrets/.compose-full.env if missing (never prints secrets).

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INFRA_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
COMPOSE_FILE="${INFRA_DIR}/docker-compose.yml"
SECRETS_DIR="${INFRA_DIR}/secrets"

bash "${SCRIPT_DIR}/create-dev-secrets.sh"

read_secret() {
  tr -d '\r\n' < "${SECRETS_DIR}/$1"
}

COMPOSE_ENV="${SECRETS_DIR}/.compose-full.env"
umask 077
cat > "${COMPOSE_ENV}" <<EOF
DB_PASSWORD=$(read_secret app_password.txt)
FLYWAY_PASSWORD=$(read_secret migrator_password.txt)
ROLE_MANAGER_DB_PASSWORD=$(read_secret role_manager_password.txt)
JWT_SECRET=$(read_secret jwt_secret.txt)
REFRESH_TOKEN_PEPPER=$(read_secret refresh_token_pepper.txt)
APP_TICKET_HMAC_KEYS={"1":"$(read_secret ticket_hmac_key_1.txt)"}
APP_TICKET_ACTIVE_KEY_VERSION=1
EOF
chmod 600 "${COMPOSE_ENV}"

echo "Starting CinePulse full demo stack (--profile full)..."
docker compose -f "${COMPOSE_FILE}" --profile full up -d --build

echo "Waiting for http://localhost:5173/api/v1/cities..."
for _ in $(seq 1 60); do
  if curl -fsS "http://localhost:5173/api/v1/cities" > /dev/null 2>&1; then
    echo "CinePulse demo is ready at http://localhost:5173 (Backend API at http://localhost:8080)."
    exit 0
  fi
  sleep 3
done

echo "ERROR: CinePulse full stack did not become ready within 3 minutes." >&2
exit 1
