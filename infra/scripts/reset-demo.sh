#!/usr/bin/env bash
set -euo pipefail

# Stops all containers, wipes Docker volumes (PostgreSQL & Redis), and starts a fresh seeded demo stack.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
COMPOSE_FILE="${SCRIPT_DIR}/../docker-compose.yml"

echo "Resetting CinePulse demo volumes (postgres + redis)..."
docker compose -f "${COMPOSE_FILE}" --profile full down -v
bash "${SCRIPT_DIR}/start-demo.sh"
