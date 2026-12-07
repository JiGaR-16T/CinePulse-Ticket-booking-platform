#!/bin/bash
set -euo pipefail

# Generate local development secret files in infra/secrets/ if missing.
# Never overwrites existing files and never prints secret values.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SECRETS_DIR="$(cd "${SCRIPT_DIR}/../secrets" && pwd)"

FILES=(
  "postgres_password.txt"
  "migrator_password.txt"
  "app_password.txt"
  "role_manager_password.txt"
  "jwt_secret.txt"
  "refresh_token_pepper.txt"
  "ticket_hmac_key_1.txt"
)

umask 077

for fname in "${FILES[@]}"; do
  target="${SECRETS_DIR}/${fname}"
  if [[ -e "$target" ]]; then
    echo "KEEP: ${fname} already exists (not overwritten)"
  else
    openssl rand -hex 32 | tr -d '\r\n' > "$target"
    chmod 600 "$target"
    echo "CREATED: ${fname} (32-byte hex secret, mode 600)"
  fi
done
