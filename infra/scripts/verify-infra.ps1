$ErrorActionPreference = "Stop"

# CinePulse Infrastructure Verification Script (PowerShell equivalent, checks a through j)
# Starts from a clean volume state, prints PASS/FAIL per check, exits non-zero on any FAIL.
# Never prints secret values.

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$infraDir = Resolve-Path (Join-Path $scriptDir "..")
$composeFile = Join-Path $infraDir "docker-compose.yml"
$secretsDir = Join-Path $infraDir "secrets"

$script:failCount = 0

function Pass([string]$msg) {
    Write-Output "[PASS] $msg"
}

function Fail([string]$msg) {
    Write-Output "[FAIL] $msg"
    $script:failCount++
}

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    Write-Error "docker is not installed or not on PATH"
    exit 1
}

docker compose version *> $null
if ($LASTEXITCODE -ne 0) {
    Write-Error "docker compose v2 is not available"
    exit 1
}

$secretNames = @("postgres_password.txt", "migrator_password.txt", "app_password.txt", "role_manager_password.txt")
foreach ($s in $secretNames) {
    if (-not (Test-Path (Join-Path $secretsDir $s))) {
        Write-Error "Missing secret file infra\secrets\$s. Run .\infra\scripts\create-dev-secrets.ps1 first."
        exit 1
    }
}

Write-Output "Resetting Compose stack to clean state..."
docker compose -f $composeFile down -v
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
docker compose -f $composeFile up -d --wait
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

function Invoke-PgQuery([string]$user, [string]$pw, [string]$sql) {
    $out = docker exec -i -e "PGPASSWORD=$pw" cinepulse-postgres psql -h 127.0.0.1 -p 5432 -U $user -d cinepulse_db -At -v ON_ERROR_STOP=1 -c $sql 2>&1
    return @{ Code = $LASTEXITCODE; Output = ($out -join "`n").Trim() }
}

$pgPw = (Get-Content (Join-Path $secretsDir "postgres_password.txt") -Raw).Trim()
$migratorPw = (Get-Content (Join-Path $secretsDir "migrator_password.txt") -Raw).Trim()
$appPw = (Get-Content (Join-Path $secretsDir "app_password.txt") -Raw).Trim()
$roleMgrPw = (Get-Content (Join-Path $secretsDir "role_manager_password.txt") -Raw).Trim()

# (a) postgres and redis report healthy
$pgHealth = (docker inspect -f "{{.State.Health.Status}}" cinepulse-postgres 2>$null)
$rdHealth = (docker inspect -f "{{.State.Health.Status}}" cinepulse-redis 2>$null)
if ($pgHealth -eq "healthy" -and $rdHealth -eq "healthy") {
    Pass "a. postgres ($pgHealth) and redis ($rdHealth) report healthy"
} else {
    Fail "a. container health mismatch: postgres=$pgHealth, redis=$rdHealth"
}

# (b) password_encryption and pg_hba_file_rules
$pwEnc = (Invoke-PgQuery "postgres" $pgPw "SHOW password_encryption;").Output
$hbaRes = Invoke-PgQuery "postgres" $pgPw "SELECT coalesce(type,'')||'|'||coalesce(array_to_string(database,','),'')||'|'||coalesce(array_to_string(user_name,','),'')||'|'||coalesce(address,'')||'|'||coalesce(auth_method,'') FROM pg_hba_file_rules ORDER BY line_number;"
Write-Output "pg_hba_file_rules:"
Write-Output $hbaRes.Output
$hbaLines = $hbaRes.Output -split "`n"
$md5Hits = $hbaLines | Where-Object { $_ -match "\|md5$" }
$hostTrustHits = $hbaLines | Where-Object { $_ -match "^host.*\|trust$" }
if ($pwEnc -eq "scram-sha-256" -and -not $md5Hits -and -not $hostTrustHits) {
    Pass "b. password_encryption=scram-sha-256, zero md5 rules, zero host trust rules"
} else {
    Fail "b. password_encryption=$pwEnc, md5=$($md5Hits.Count), host_trust=$($hostTrustHits.Count)"
}

# (c) Extensions
$extCount = (Invoke-PgQuery "postgres" $pgPw "SELECT count(*) FROM pg_extension e JOIN pg_namespace n ON n.oid = e.extnamespace WHERE e.extname IN ('pg_trgm','btree_gist','pgcrypto') AND n.nspname = 'public';").Output
if ($extCount -eq "3") {
    Pass "c. extensions pg_trgm, btree_gist, pgcrypto exist in schema public"
} else {
    Fail "c. expected 3 extensions in schema public, found $extCount"
}

# (d) Roles
$roleCount = (Invoke-PgQuery "postgres" $pgPw "SELECT count(*) FROM pg_roles WHERE rolname IN ('cinepulse_migrator','cinepulse_app','cinepulse_role_manager') AND rolsuper = false AND rolcreatedb = false AND rolcreaterole = false AND rolreplication = false AND rolbypassrls = false AND rolcanlogin = true;").Output
if ($roleCount -eq "3") {
    Pass "d. all 3 roles exist with non-privileged login attributes"
} else {
    Fail "d. expected 3 matching least-privilege roles, found $roleCount"
}

# (e) Schema privileges
$privOk = (Invoke-PgQuery "postgres" $pgPw "SELECT (has_schema_privilege('cinepulse_migrator','public','CREATE') AND has_schema_privilege('cinepulse_migrator','public','USAGE') AND has_schema_privilege('cinepulse_app','public','USAGE') AND NOT has_schema_privilege('cinepulse_app','public','CREATE') AND has_schema_privilege('cinepulse_role_manager','public','USAGE') AND NOT has_schema_privilege('cinepulse_role_manager','public','CREATE'))::text;").Output
if ($privOk -eq "t") {
    Pass "e. schema privileges match (migrator USAGE+CREATE; app & role_manager USAGE only)"
} else {
    Fail "e. schema privileges check returned $privOk"
}

# (f) PUBLIC has no CONNECT
$pubConnect = (Invoke-PgQuery "postgres" $pgPw "SELECT CASE WHEN datacl IS NULL THEN -1 ELSE (SELECT count(*) FROM aclexplode(datacl) WHERE grantee = 0 AND privilege_type = 'CONNECT') END FROM pg_database WHERE datname = 'cinepulse_db';").Output
if ($pubConnect -eq "0") {
    Pass "f. PUBLIC has zero CONNECT privilege on cinepulse_db"
} else {
    Fail "f. PUBLIC CONNECT check returned $pubConnect (expected 0)"
}

# (g) TCP auth
$tcpOk = $true
foreach ($pair in @(@("cinepulse_migrator", $migratorPw), @("cinepulse_app", $appPw), @("cinepulse_role_manager", $roleMgrPw))) {
    $res = Invoke-PgQuery $pair[0] $pair[1] "SELECT 1;"
    if ($res.Code -ne 0) { $tcpOk = $false }
}
$badRes = Invoke-PgQuery "cinepulse_app" "invalid-wrong-password-test" "SELECT 1;"
if ($badRes.Code -eq 0) { $tcpOk = $false }
if ($tcpOk) {
    Pass "g. TCP connections succeed for all 3 roles and reject wrong password"
} else {
    Fail "g. TCP authentication check failed"
}

# (h) CREATE TABLE boundary
$ddlOk = $true
if ((Invoke-PgQuery "cinepulse_app" $appPw "CREATE TABLE public.t(x int);").Code -eq 0) { $ddlOk = $false }
if ((Invoke-PgQuery "cinepulse_role_manager" $roleMgrPw "CREATE TABLE public.t(x int);").Code -eq 0) { $ddlOk = $false }
if ((Invoke-PgQuery "cinepulse_migrator" $migratorPw "CREATE TABLE public.t(x int); DROP TABLE public.t;").Code -ne 0) { $ddlOk = $false }
if ($ddlOk) {
    Pass "h. CREATE TABLE denied for app/role_manager and allowed+cleaned up for migrator"
} else {
    Fail "h. CREATE TABLE privilege boundary check failed"
}

# (i) Redis checks
$rdPing = (docker exec cinepulse-redis redis-cli ping).Trim()
$rdSet1 = (docker exec cinepulse-redis redis-cli SET cinepulse:verify:lock v NX EX 5).Trim()
$rdSet2 = (docker exec cinepulse-redis redis-cli SET cinepulse:verify:lock v NX EX 5).Trim()
Start-Sleep -Seconds 6
$rdAfter = (docker exec cinepulse-redis redis-cli GET cinepulse:verify:lock).Trim()
if ($rdPing -eq "PONG" -and $rdSet1 -eq "OK" -and [string]::IsNullOrEmpty($rdSet2) -and [string]::IsNullOrEmpty($rdAfter)) {
    Pass "i. Redis PING=PONG, NX lock mutual exclusion works, and key expires after TTL"
} else {
    Fail "i. Redis check failed (ping=$rdPing, set1=$rdSet1, set2=$rdSet2, after=$rdAfter)"
}

# (j) Re-running docker compose up -d on existing volume
$beforeLogs = ((docker logs cinepulse-postgres 2>&1) | Select-String -SimpleMatch "CinePulse PostgreSQL bootstrap complete").Count
docker compose -f $composeFile up -d --wait
if ($LASTEXITCODE -ne 0) {
    Fail "j. docker compose up -d failed on existing volume"
} else {
    $afterLogs = ((docker logs cinepulse-postgres 2>&1) | Select-String -SimpleMatch "CinePulse PostgreSQL bootstrap complete").Count
    if ($beforeLogs -eq 1 -and $afterLogs -eq 1) {
        Pass "j. Re-running docker compose up -d exits cleanly and does not re-run init script"
    } else {
        Fail "j. Init script re-run check failed (before=$beforeLogs, after=$afterLogs)"
    }
}

if ($script:failCount -gt 0) {
    Write-Error "Verification finished with $($script:failCount) failure(s)."
    exit 1
}

Write-Output "All infrastructure verification checks (a-j) PASSED."
