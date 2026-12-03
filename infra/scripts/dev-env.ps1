# Dot-source this file in PowerShell: . .\infra\scripts\dev-env.ps1
# Exports database and Redis environment variables into the current shell
# by reading untracked infra\secrets\*.txt without printing any secret values.

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$secretsDir = Resolve-Path (Join-Path $scriptDir "..\secrets")

function Read-CinePulseSecret([string]$fileName) {
    $path = Join-Path $secretsDir $fileName
    if (-not (Test-Path $path)) {
        throw "Missing secret file: infra\secrets\$fileName"
    }
    return ([System.IO.File]::ReadAllText($path)).Trim("`r", "`n")
}

$env:DB_URL = "jdbc:postgresql://127.0.0.1:5432/cinepulse_db"
$env:DB_USER = "cinepulse_app"
$env:DB_PASSWORD = Read-CinePulseSecret "app_password.txt"

$env:FLYWAY_USER = "cinepulse_migrator"
$env:FLYWAY_PASSWORD = Read-CinePulseSecret "migrator_password.txt"

$env:ROLE_MANAGER_DB_URL = "jdbc:postgresql://127.0.0.1:5432/cinepulse_db"
$env:ROLE_MANAGER_DB_USER = "cinepulse_role_manager"
$env:ROLE_MANAGER_DB_PASSWORD = Read-CinePulseSecret "role_manager_password.txt"

$env:REDIS_HOST = "127.0.0.1"
$env:REDIS_PORT = "6379"

Remove-Item Function:Read-CinePulseSecret -ErrorAction SilentlyContinue
Write-Output "CinePulse dev environment variables loaded (secrets kept hidden)."
