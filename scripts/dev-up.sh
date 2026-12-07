#!/bin/bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
SECRETS_DIR="${REPO_ROOT}/infra/secrets"
BACKEND_DIR="${REPO_ROOT}/backend"
FRONTEND_DIR="${REPO_ROOT}/frontend"
COMPOSE_FILE="${REPO_ROOT}/infra/docker-compose.yml"
PID_FILE="${SECRETS_DIR}/.dev-pids"

"${REPO_ROOT}/infra/scripts/create-dev-secrets.sh" >/dev/null

docker compose -f "${COMPOSE_FILE}" up -d --wait >/dev/null

# shellcheck disable=SC1091
source "${REPO_ROOT}/infra/scripts/dev-env.sh" >/dev/null
export SPRING_PROFILES_ACTIVE=dev
export PAYMENT_MODE=MOCK
export WHATSAPP_MODE=MOCK
export WHATSAPP_TEST_ENABLED=false
export WHATSAPP_LIVE_ENABLED=false

BACKEND_PID=""
FRONTEND_PID=""
if [[ -f "${PID_FILE}" ]]; then
  # shellcheck disable=SC1090
  source "${PID_FILE}" || true
fi

if ! curl -fsS http://127.0.0.1:8080/actuator/health >/dev/null 2>&1; then
  (
    cd "${BACKEND_DIR}"
    nohup ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev \
      >"${SECRETS_DIR}/dev-backend.log" 2>"${SECRETS_DIR}/dev-backend.err.log" &
    echo $! > "${SECRETS_DIR}/.backend.pid"
  )
  BACKEND_PID="$(cat "${SECRETS_DIR}/.backend.pid")"
  rm -f "${SECRETS_DIR}/.backend.pid"
fi

for _ in $(seq 1 60); do
  if curl -fsS http://127.0.0.1:8080/actuator/health 2>/dev/null | grep -q '"status":"UP"'; then
    break
  fi
  sleep 2
done

if [[ ! -d "${FRONTEND_DIR}/node_modules" ]]; then
  (cd "${FRONTEND_DIR}" && npm ci >/dev/null)
fi

if ! curl -fsS http://localhost:5173 >/dev/null 2>&1; then
  (
    cd "${FRONTEND_DIR}"
    nohup npm run dev >"${SECRETS_DIR}/dev-frontend.log" 2>"${SECRETS_DIR}/dev-frontend.err.log" &
    echo $! > "${SECRETS_DIR}/.frontend.pid"
  )
  FRONTEND_PID="$(cat "${SECRETS_DIR}/.frontend.pid")"
  rm -f "${SECRETS_DIR}/.frontend.pid"
fi

for _ in $(seq 1 30); do
  if curl -fsS http://localhost:5173 >/dev/null 2>&1; then
    break
  fi
  sleep 1
done

cat > "${PID_FILE}" <<EOF
BACKEND_PID=${BACKEND_PID}
FRONTEND_PID=${FRONTEND_PID}
EOF

echo "Frontend URL  : http://localhost:5173"
echo "Backend API   : http://localhost:8080"
echo "Admin Login   : admin@cinepulse.local / Admin@12345"
echo "Customer Login: aarav@cinepulse.local / User@12345"
