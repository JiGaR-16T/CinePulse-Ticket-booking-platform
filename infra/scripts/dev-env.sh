#!/bin/bash
# Source this file (do not execute directly): . infra/scripts/dev-env.sh
# Exports database and Redis environment variables into the current shell
# by reading untracked infra/secrets/*.txt without printing any secret values.

_DEV_ENV_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
_SECRETS_DIR="${_DEV_ENV_DIR}/../secrets"

_read_dev_secret() {
  local fname="$1"
  local fpath="${_SECRETS_DIR}/${fname}"
  if [[ ! -r "$fpath" ]]; then
    echo "ERROR: Missing or unreadable secret file: infra/secrets/${fname}. Run ./infra/scripts/create-dev-secrets.sh first." >&2
    return 1
  fi
  tr -d '\r\n' < "$fpath"
}

export DB_URL="jdbc:postgresql://127.0.0.1:5432/cinepulse_db"
export DB_USER="cinepulse_app"
export DB_PASSWORD="$(_read_dev_secret app_password.txt)"

export FLYWAY_USER="cinepulse_migrator"
export FLYWAY_PASSWORD="$(_read_dev_secret migrator_password.txt)"

export ROLE_MANAGER_DB_URL="jdbc:postgresql://127.0.0.1:5432/cinepulse_db"
export ROLE_MANAGER_DB_USER="cinepulse_role_manager"
export ROLE_MANAGER_DB_PASSWORD="$(_read_dev_secret role_manager_password.txt)"

export REDIS_HOST="127.0.0.1"
export REDIS_PORT="6379"

export JWT_SECRET="$(_read_dev_secret jwt_secret.txt)"
export REFRESH_TOKEN_PEPPER="$(_read_dev_secret refresh_token_pepper.txt)"
_TICKET_KEY_1="$(_read_dev_secret ticket_hmac_key_1.txt)"
export APP_TICKET_HMAC_KEYS="{\"1\":\"${_TICKET_KEY_1}\"}"
export APP_TICKET_ACTIVE_KEY_VERSION="1"

unset _DEV_ENV_DIR _SECRETS_DIR _TICKET_KEY_1
unset -f _read_dev_secret
echo "CinePulse dev environment variables loaded (secrets kept hidden)."
