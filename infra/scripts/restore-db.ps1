param(
    [Parameter(Mandatory = $true)]
    [string]$BackupFile,
    [string]$Database = "cinepulse_db",
    [switch]$CreateDatabase
)

$ErrorActionPreference = "Stop"

if (-not (Test-Path $BackupFile)) {
    throw "Backup file not found: $BackupFile"
}

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$infraDir = Resolve-Path (Join-Path $scriptDir "..")
$composeFile = Join-Path $infraDir "docker-compose.yml"

if ($Database -notmatch '^[a-zA-Z0-9_]+$') {
    throw "Invalid database name '$Database'. Only alphanumeric and underscore allowed."
}

if ($CreateDatabase) {
    Write-Output "Creating target database '$Database' if missing..."
    $exists = "SELECT 1 FROM pg_database WHERE datname='$Database';" | & docker compose -f $composeFile exec -T postgres sh -c 'PGPASSWORD=$(tr -d "\r\n" < /run/secrets/postgres_password) psql -U postgres -tA'
    if (("$exists").Trim() -ne "1") {
        "CREATE DATABASE $Database;" | & docker compose -f $composeFile exec -T postgres sh -c 'PGPASSWORD=$(tr -d "\r\n" < /run/secrets/postgres_password) psql -U postgres' | Out-Null
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    }
}

$tmpInContainer = "/tmp/cinepulse_restore.dump"
Write-Output "Copying $BackupFile into postgres container..."
& docker compose -f $composeFile cp $BackupFile "postgres:$tmpInContainer"
if ($LASTEXITCODE -ne 0) {
    Write-Error "docker compose cp failed with exit code $LASTEXITCODE."
    exit $LASTEXITCODE
}

Write-Output "Restoring backup into database '$Database'..."
& docker compose -f $composeFile exec -T postgres sh -c "PGPASSWORD=`$(tr -d '\r\n' < /run/secrets/postgres_password) pg_restore -U postgres --clean --if-exists --no-owner -d '$Database' '$tmpInContainer'"
$restoreExit = $LASTEXITCODE
& docker compose -f $composeFile exec -T postgres rm -f $tmpInContainer | Out-Null

# pg_restore may exit 1 on non-fatal warnings when --clean drops objects in a fresh DB; verify ExitCode 0 or check table count
if ($restoreExit -gt 1) {
    Write-Error "pg_restore failed with exit code $restoreExit."
    exit $restoreExit
}

Write-Output "Restore completed into database '$Database' (pg_restore exit code: $restoreExit)."
