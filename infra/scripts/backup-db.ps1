param(
    [string]$OutputFile = "",
    [string]$Database = "cinepulse_db"
)

$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$infraDir = Resolve-Path (Join-Path $scriptDir "..")
$composeFile = Join-Path $infraDir "docker-compose.yml"
$backupsDir = Join-Path $infraDir "backups"

if (-not (Test-Path $backupsDir)) {
    New-Item -ItemType Directory -Path $backupsDir | Out-Null
}

if ([string]::IsNullOrWhiteSpace($OutputFile)) {
    $stamp = Get-Date -Format "yyyyMMdd-HHmmss"
    $OutputFile = Join-Path $backupsDir "cinepulse-$Database-$stamp.dump"
}

Write-Output "Backing up database '$Database' to $OutputFile..."
# Use docker cp from container so binary .dump stream is never mangled by PowerShell pipeline encoding
$tmpInContainer = "/tmp/cinepulse_backup.dump"
& docker compose -f $composeFile exec -T postgres sh -c "PGPASSWORD=`$(tr -d '\r\n' < /run/secrets/postgres_password) pg_dump -U postgres -Fc -f '$tmpInContainer' -d '$Database'"
if ($LASTEXITCODE -ne 0) {
    Write-Error "pg_dump failed with exit code $LASTEXITCODE."
    exit $LASTEXITCODE
}
& docker compose -f $composeFile cp "postgres:$tmpInContainer" $OutputFile
$cpExit = $LASTEXITCODE
& docker compose -f $composeFile exec -T postgres rm -f $tmpInContainer | Out-Null
if ($cpExit -ne 0) {
    Write-Error "docker compose cp failed with exit code $cpExit."
    exit $cpExit
}

$size = (Get-Item $OutputFile).Length
Write-Output "Backup complete: $OutputFile ($size bytes)"
