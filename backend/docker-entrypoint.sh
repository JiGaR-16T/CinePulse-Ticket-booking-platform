#!/bin/sh
set -e

# Parse Render/Heroku-style DATABASE_URL (postgres[ql]://user:pass@host[:port]/db[?params])
if [ -z "${DB_URL:-}" ] && [ -n "${DATABASE_URL:-}" ]; then
  proto_stripped="${DATABASE_URL#*://}"
  creds_host="${proto_stripped%%/*}"
  db_and_query="${proto_stripped#*/}"
  case "$creds_host" in
    *@*)
      creds="${creds_host%%@*}"
      hostport="${creds_host#*@}"
      url_user="${creds%%:*}"
      url_pass="${creds#*:}"
      ;;
    *)
      hostport="$creds_host"
      url_user=""
      url_pass=""
      ;;
  esac
  case "$hostport" in
    *:*) ;;
    *) hostport="${hostport}:5432" ;;
  esac
  export DB_URL="jdbc:postgresql://${hostport}/${db_and_query}"
  if [ -z "${DB_USER:-}" ] && [ -n "$url_user" ]; then export DB_USER="$url_user"; fi
  if [ -z "${DB_PASSWORD:-}" ] && [ -n "$url_pass" ]; then export DB_PASSWORD="$url_pass"; fi
  if [ -z "${FLYWAY_USER:-}" ] && [ -n "${DB_USER:-}" ]; then export FLYWAY_USER="$DB_USER"; fi
  if [ -z "${FLYWAY_PASSWORD:-}" ] && [ -n "${DB_PASSWORD:-}" ]; then export FLYWAY_PASSWORD="$DB_PASSWORD"; fi
fi

# Parse REDIS_URL (redis[s]://[user:pass@]host:port)
if [ -z "${REDIS_HOST:-}" ] && [ -n "${REDIS_URL:-}" ]; then
  case "$REDIS_URL" in
    rediss://*) export SPRING_DATA_REDIS_SSL_ENABLED="true" ;;
  esac
  r_stripped="${REDIS_URL#*://}"
  r_stripped="${r_stripped%%/*}"
  r_stripped="${r_stripped%%\?*}"
  case "$r_stripped" in
    *@*)
      r_creds="${r_stripped%%@*}"
      r_hostport="${r_stripped#*@}"
      r_pass="${r_creds#*:}"
      if [ -n "$r_pass" ] && [ -z "${SPRING_DATA_REDIS_PASSWORD:-}" ]; then
        export SPRING_DATA_REDIS_PASSWORD="$r_pass"
      fi
      ;;
    *)
      r_hostport="$r_stripped"
      ;;
  esac
  export REDIS_HOST="${r_hostport%%:*}"
  case "$r_hostport" in
    *:*) export REDIS_PORT="${r_hostport#*:}" ;;
    *) export REDIS_PORT="6379" ;;
  esac
fi

# Ensure APP_TICKET_HMAC_KEYS is valid JSON if a raw string secret was generated
if [ -n "${TICKET_HMAC_SECRET:-}" ] && [ -z "${APP_TICKET_HMAC_KEYS:-}" ]; then
  export APP_TICKET_HMAC_KEYS="{\"1\":\"${TICKET_HMAC_SECRET}\"}"
  export APP_TICKET_ACTIVE_KEY_VERSION="${APP_TICKET_ACTIVE_KEY_VERSION:-1}"
fi

exec java ${JAVA_OPTS:-} -Dserver.port="${PORT:-8080}" -jar cinepulse-backend-*.jar
