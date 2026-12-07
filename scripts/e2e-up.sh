#!/bin/bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
SECRETS_DIR="${REPO_ROOT}/infra/secrets"
BACKEND_DIR="${REPO_ROOT}/backend"
FRONTEND_DIR="${REPO_ROOT}/frontend"
COMPOSE_FILE="${REPO_ROOT}/infra/docker-compose.yml"
PID_FILE="${SECRETS_DIR}/.e2e-pids"

HOLD_MINUTES="${E2E_HOLD_MINUTES:-10}"
WHATSAPP_MODE="${WHATSAPP_MODE:-MOCK}"
SKIP_RESET="${E2E_SKIP_RESET:-false}"

"${SCRIPT_DIR}/e2e-down.sh" >/dev/null 2>&1 || true
"${REPO_ROOT}/infra/scripts/create-dev-secrets.sh" >/dev/null

if [[ "${SKIP_RESET}" != "true" ]]; then
  docker compose -f "${COMPOSE_FILE}" down -v >/dev/null
fi
docker compose -f "${COMPOSE_FILE}" up -d --wait >/dev/null

# shellcheck disable=SC1091
source "${REPO_ROOT}/infra/scripts/dev-env.sh" >/dev/null
export SPRING_PROFILES_ACTIVE=dev
export PAYMENT_MODE=MOCK
export WHATSAPP_MODE="${WHATSAPP_MODE}"
export WHATSAPP_TEST_ENABLED=$([[ "${WHATSAPP_MODE}" == "TEST" ]] && echo "true" || echo "false")
export WHATSAPP_LIVE_ENABLED=false
export CINEPULSE_BOOKING_HOLD_MINUTES="${HOLD_MINUTES}"

(
  cd "${BACKEND_DIR}"
  nohup ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev \
    -Dspring-boot.run.arguments="--cinepulse.booking.hold-minutes=${HOLD_MINUTES}" \
    >"${SECRETS_DIR}/e2e-backend.log" 2>"${SECRETS_DIR}/e2e-backend.err.log" &
  echo $! > "${SECRETS_DIR}/.e2e-backend.pid"
)
BACKEND_PID="$(cat "${SECRETS_DIR}/.e2e-backend.pid")"
rm -f "${SECRETS_DIR}/.e2e-backend.pid"

for _ in $(seq 1 90); do
  if curl -fsS http://127.0.0.1:8080/actuator/health 2>/dev/null | grep -q '"status":"UP"'; then
    break
  fi
  sleep 2
done

(
  cd "${FRONTEND_DIR}"
  nohup npm run dev -- --host localhost --port 5173 --strictPort \
    >"${SECRETS_DIR}/e2e-frontend.log" 2>"${SECRETS_DIR}/e2e-frontend.err.log" &
  echo $! > "${SECRETS_DIR}/.e2e-frontend.pid"
)
FRONTEND_PID="$(cat "${SECRETS_DIR}/.e2e-frontend.pid")"
rm -f "${SECRETS_DIR}/.e2e-frontend.pid"

for _ in $(seq 1 30); do
  if curl -fsS http://127.0.0.1:5173 >/dev/null 2>&1; then
    break
  fi
  sleep 1
done

cat > "${PID_FILE}" <<EOF
BACKEND_PID=${BACKEND_PID}
FRONTEND_PID=${FRONTEND_PID}
EOF

echo "E2E stack UP: Frontend=http://127.0.0.1:5173 Backend=http://127.0.0.1:8080 HoldMinutes=${HOLD_MINUTES} WhatsappMode=${WHATSAPP_MODE}"
