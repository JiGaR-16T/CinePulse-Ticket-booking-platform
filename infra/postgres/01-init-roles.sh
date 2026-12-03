#!/bin/bash
set -euo pipefail

# CinePulse PostgreSQL 16 First-Boot Bootstrap
# Runs once as the postgres superuser when the data volume is empty.
# Never logs or echoes secret values.

read_secret() {
  local name="$1"
  local file_var="${name}_FILE"
  local val=""

  if [[ -n "${!file_var:-}" ]]; then
    local file_path="${!file_var}"
    if [[ ! -r "$file_path" ]]; then
      echo "ERROR: Secret file for ${name} is missing or unreadable at ${file_path}" >&2
      exit 1
    fi
    val="$(tr -d '\r\n' < "$file_path")"
  elif [[ -n "${!name:-}" ]]; then
    val="$(printf '%s' "${!name}" | tr -d '\r\n')"
  else
    echo "ERROR: Required secret ${name} (or ${file_var}) is not set" >&2
    exit 1
  fi

  if [[ ${#val} -lt 16 ]]; then
    echo "ERROR: Secret ${name} must be at least 16 characters long" >&2
    exit 1
  fi

  printf '%s' "$val"
}

FLYWAY_PW="$(read_secret FLYWAY_PASSWORD)"
APP_PW="$(read_secret DB_PASSWORD)"
ROLE_MANAGER_PW="$(read_secret ROLE_MANAGER_DB_PASSWORD)"

# Ensure local Unix socket connection under the postgres OS user without PGHOST interference
unset PGHOST

psql -v ON_ERROR_STOP=1 \
     --username "${POSTGRES_USER:-postgres}" \
     --dbname "${POSTGRES_DB:-cinepulse_db}" \
     -v migrator_pw="$FLYWAY_PW" \
     -v app_pw="$APP_PW" \
     -v role_manager_pw="$ROLE_MANAGER_PW" <<'EOSQL'
-- 1. Enforce SCRAM-SHA-256 password encryption for role creation in this session
SET password_encryption = 'scram-sha-256';

-- 2. Lock down PUBLIC defaults on database and schema
REVOKE ALL ON DATABASE cinepulse_db FROM PUBLIC;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;

-- 3. Install required trusted extensions in schema public as superuser
CREATE EXTENSION IF NOT EXISTS pg_trgm SCHEMA public;
CREATE EXTENSION IF NOT EXISTS btree_gist SCHEMA public;
CREATE EXTENSION IF NOT EXISTS pgcrypto SCHEMA public;

-- 4. Create the three strictly unprivileged login roles idempotently (never alter existing passwords)
SELECT format(
  'CREATE ROLE cinepulse_migrator WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD %L',
  :'migrator_pw'
)
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'cinepulse_migrator')
\gexec

SELECT format(
  'CREATE ROLE cinepulse_app WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD %L',
  :'app_pw'
)
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'cinepulse_app')
\gexec

SELECT format(
  'CREATE ROLE cinepulse_role_manager WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD %L',
  :'role_manager_pw'
)
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'cinepulse_role_manager')
\gexec

-- 5. Grant database CONNECT and schema privileges
GRANT CONNECT ON DATABASE cinepulse_db TO cinepulse_migrator, cinepulse_app, cinepulse_role_manager;
GRANT USAGE ON SCHEMA public TO cinepulse_migrator, cinepulse_app, cinepulse_role_manager;
GRANT CREATE ON SCHEMA public TO cinepulse_migrator;

-- 6. Lock down default privileges for objects created by cinepulse_migrator
-- Note: function default EXECUTE is granted globally to PUBLIC in PostgreSQL, so REVOKE must be global (no IN SCHEMA)
ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;
ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator IN SCHEMA public REVOKE ALL ON TABLES FROM PUBLIC;
ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator IN SCHEMA public REVOKE ALL ON SEQUENCES FROM PUBLIC;
EOSQL

echo "CinePulse PostgreSQL bootstrap complete: extensions (pg_trgm, btree_gist, pgcrypto) and roles (cinepulse_migrator, cinepulse_app, cinepulse_role_manager) initialized."
