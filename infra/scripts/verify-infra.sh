#!/bin/bash
set -euo pipefail

# CinePulse Infrastructure Verification Script (checks a through j)
# Starts from a clean volume state, prints PASS/FAIL per check, exits non-zero on any FAIL.
# Never prints secret values.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INFRA_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
COMPOSE_FILE="${INFRA_DIR}/docker-compose.yml"
SECRETS_DIR="${INFRA_DIR}/secrets"

FAIL_COUNT=0

pass() {
  echo "[PASS] $1"
}

fail() {
  echo "[FAIL] $1"
  FAIL_COUNT=$((FAIL_COUNT + 1))
}

if ! command -v docker >/dev/null 2>&1; then
  echo "ERROR: docker is not installed or not on PATH" >&2
  exit 1
fi
if ! docker compose version >/dev/null 2>&1; then
  echo "ERROR: docker compose v2 is not available" >&2
  exit 1
fi

for s in postgres_password.txt migrator_password.txt app_password.txt role_manager_password.txt; do
  if [[ ! -r "${SECRETS_DIR}/${s}" ]]; then
    echo "ERROR: Missing secret file infra/secrets/${s}. Run ./infra/scripts/create-dev-secrets.sh first." >&2
    exit 1
  fi
done

echo "Resetting Compose stack to clean state..."
docker compose -f "$COMPOSE_FILE" down -v
docker compose -f "$COMPOSE_FILE" up -d --wait

pg_query() {
  local user="$1"
  local pw="$2"
  local sql="$3"
  docker exec -i -e PGPASSWORD="$pw" cinepulse-postgres \
    psql -h 127.0.0.1 -p 5432 -U "$user" -d cinepulse_db -At -v ON_ERROR_STOP=1 -c "$sql"
}

PG_PW="$(tr -d '\r\n' < "${SECRETS_DIR}/postgres_password.txt")"
MIGRATOR_PW="$(tr -d '\r\n' < "${SECRETS_DIR}/migrator_password.txt")"
APP_PW="$(tr -d '\r\n' < "${SECRETS_DIR}/app_password.txt")"
ROLE_MGR_PW="$(tr -d '\r\n' < "${SECRETS_DIR}/role_manager_password.txt")"

# (a) postgres and redis report healthy
pg_health="$(docker inspect -f '{{.State.Health.Status}}' cinepulse-postgres 2>/dev/null || echo 'missing')"
rd_health="$(docker inspect -f '{{.State.Health.Status}}' cinepulse-redis 2>/dev/null || echo 'missing')"
if [[ "$pg_health" == "healthy" && "$rd_health" == "healthy" ]]; then
  pass "a. postgres (${pg_health}) and redis (${rd_health}) report healthy"
else
  fail "a. container health mismatch: postgres=${pg_health}, redis=${rd_health}"
fi

# (b) password_encryption = scram-sha-256 & pg_hba_file_rules inspection
pw_enc="$(pg_query postgres "$PG_PW" "SHOW password_encryption;")"
hba_rules="$(pg_query postgres "$PG_PW" "SELECT coalesce(type,'')||'|'||coalesce(array_to_string(database,','),'')||'|'||coalesce(array_to_string(user_name,','),'')||'|'||coalesce(address,'')||'|'||coalesce(auth_method,'') FROM pg_hba_file_rules ORDER BY line_number;")"
echo "pg_hba_file_rules:"
echo "$hba_rules"
md5_hits="$(echo "$hba_rules" | grep -E '\|md5$' || true)"
host_trust_hits="$(echo "$hba_rules" | grep -E '^host.*\|trust$' || true)"
if [[ "$pw_enc" == "scram-sha-256" && -z "$md5_hits" && -z "$host_trust_hits" ]]; then
  pass "b. password_encryption=scram-sha-256, zero md5 rules, zero host trust rules"
else
  fail "b. password_encryption=${pw_enc}, md5_hits=${md5_hits:-none}, host_trust_hits=${host_trust_hits:-none}"
fi

# (c) Extensions pg_trgm, btree_gist, pgcrypto exist in cinepulse_db schema public
ext_count="$(pg_query postgres "$PG_PW" "SELECT count(*) FROM pg_extension e JOIN pg_namespace n ON n.oid = e.extnamespace WHERE e.extname IN ('pg_trgm','btree_gist','pgcrypto') AND n.nspname = 'public';")"
if [[ "$ext_count" == "3" ]]; then
  pass "c. extensions pg_trgm, btree_gist, pgcrypto exist in schema public"
else
  fail "c. expected 3 extensions in schema public, found ${ext_count}"
fi

# (d) Three roles exist with least-privilege attributes
role_count="$(pg_query postgres "$PG_PW" "SELECT count(*) FROM pg_roles WHERE rolname IN ('cinepulse_migrator','cinepulse_app','cinepulse_role_manager') AND rolsuper = false AND rolcreatedb = false AND rolcreaterole = false AND rolreplication = false AND rolbypassrls = false AND rolcanlogin = true;")"
if [[ "$role_count" == "3" ]]; then
  pass "d. all 3 roles exist with non-privileged login attributes"
else
  fail "d. expected 3 matching least-privilege roles, found ${role_count}"
fi

# (e) Schema privilege check
priv_ok="$(pg_query postgres "$PG_PW" "SELECT (has_schema_privilege('cinepulse_migrator','public','CREATE') AND has_schema_privilege('cinepulse_migrator','public','USAGE') AND has_schema_privilege('cinepulse_app','public','USAGE') AND NOT has_schema_privilege('cinepulse_app','public','CREATE') AND has_schema_privilege('cinepulse_role_manager','public','USAGE') AND NOT has_schema_privilege('cinepulse_role_manager','public','CREATE'))::text;")"
if [[ "$priv_ok" == "t" ]]; then
  pass "e. schema privileges match (migrator USAGE+CREATE; app & role_manager USAGE only)"
else
  fail "e. schema privileges check returned ${priv_ok}"
fi

# (f) PUBLIC has no CONNECT on cinepulse_db
pub_connect="$(pg_query postgres "$PG_PW" "SELECT CASE WHEN datacl IS NULL THEN -1 ELSE (SELECT count(*) FROM aclexplode(datacl) WHERE grantee = 0 AND privilege_type = 'CONNECT') END FROM pg_database WHERE datname = 'cinepulse_db';")"
if [[ "$pub_connect" == "0" ]]; then
  pass "f. PUBLIC has zero CONNECT privilege on cinepulse_db"
else
  fail "f. PUBLIC CONNECT check returned ${pub_connect} (expected 0)"
fi

# (g) TCP connections for all 3 roles + wrong password rejection
tcp_ok=true
for pair in "cinepulse_migrator:${MIGRATOR_PW}" "cinepulse_app:${APP_PW}" "cinepulse_role_manager:${ROLE_MGR_PW}"; do
  rname="${pair%%:*}"
  rpw="${pair#*:}"
  if ! pg_query "$rname" "$rpw" "SELECT 1;" >/dev/null 2>&1; then
    tcp_ok=false
  fi
done
if pg_query "cinepulse_app" "invalid-wrong-password-test" "SELECT 1;" >/dev/null 2>&1; then
  tcp_ok=false
fi
if [[ "$tcp_ok" == "true" ]]; then
  pass "g. TCP connections succeed for all 3 roles and reject wrong password"
else
  fail "g. TCP authentication check failed"
fi

# (h) CREATE TABLE denied for cinepulse_app and cinepulse_role_manager; allowed for cinepulse_migrator
ddl_ok=true
if pg_query "cinepulse_app" "$APP_PW" "CREATE TABLE public.t(x int);" >/dev/null 2>&1; then
  ddl_ok=false
fi
if pg_query "cinepulse_role_manager" "$ROLE_MGR_PW" "CREATE TABLE public.t(x int);" >/dev/null 2>&1; then
  ddl_ok=false
fi
if ! pg_query "cinepulse_migrator" "$MIGRATOR_PW" "CREATE TABLE public.t(x int); DROP TABLE public.t;" >/dev/null 2>&1; then
  ddl_ok=false
fi
if [[ "$ddl_ok" == "true" ]]; then
  pass "h. CREATE TABLE denied for app/role_manager and allowed+cleaned up for migrator"
else
  fail "h. CREATE TABLE privilege boundary check failed"
fi

# (i) Redis PING, SET NX EX 5, second NX nil, and TTL expiry
rd_ping="$(docker exec cinepulse-redis redis-cli ping)"
rd_set1="$(docker exec cinepulse-redis redis-cli SET cinepulse:verify:lock v NX EX 5)"
rd_set2="$(docker exec cinepulse-redis redis-cli SET cinepulse:verify:lock v NX EX 5)"
sleep 6
rd_after="$(docker exec cinepulse-redis redis-cli GET cinepulse:verify:lock)"
if [[ "$rd_ping" == "PONG" && "$rd_set1" == "OK" && -z "$rd_set2" && -z "$rd_after" ]]; then
  pass "i. Redis PING=PONG, NX lock mutual exclusion works, and key expires after TTL"
else
  fail "i. Redis check failed (ping=${rd_ping}, set1=${rd_set1}, set2=${rd_set2}, after=${rd_after})"
fi

# (j) Re-running docker compose up -d on existing volume exits cleanly without re-running init
before_logs="$(docker logs cinepulse-postgres 2>&1 | grep -c 'CinePulse PostgreSQL bootstrap complete' || true)"
docker compose -f "$COMPOSE_FILE" up -d --wait
after_logs="$(docker logs cinepulse-postgres 2>&1 | grep -c 'CinePulse PostgreSQL bootstrap complete' || true)"
if [[ "$before_logs" == "1" && "$after_logs" == "1" ]]; then
  pass "j. Re-running docker compose up -d exits cleanly and does not re-run init script"
else
  fail "j. Init script re-run check failed (before=${before_logs}, after=${after_logs})"
fi

if [[ $FAIL_COUNT -gt 0 ]]; then
  echo "Verification finished with ${FAIL_COUNT} failure(s)." >&2
  exit 1
fi

echo "All infrastructure verification checks (a-j) PASSED."
