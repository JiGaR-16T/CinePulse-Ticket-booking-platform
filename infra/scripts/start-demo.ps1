$ErrorActionPreference = "Stop"

# Starts the full CinePulse demo stack (postgres, redis, backend, frontend) via Docker Compose --profile full.
# Generates local dev secrets and untracked infra/secrets/.compose-full.env if missing (never prints secrets).

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$infraDir = Resolve-Path (Join-Path $scriptDir "..")
$composeFile = Join-Path $infraDir "docker-compose.yml"
$secretsDir = Join-Path $infraDir "secrets"

& (Join-Path $scriptDir "create-dev-secrets.ps1")

function Read-SecretTrimmed([string]$fileName) {
    return ([System.IO.File]::ReadAllText((Join-Path $secretsDir $fileName))).Trim("`r", "`n")
}

$composeEnvPath = Join-Path $secretsDir ".compose-full.env"
$lines = @(
    ("DB_PASSWORD=" + (Read-SecretTrimmed "app_password.txt"))
    ("FLYWAY_PASSWORD=" + (Read-SecretTrimmed "migrator_password.txt"))
    ("ROLE_MANAGER_DB_PASSWORD=" + (Read-SecretTrimmed "role_manager_password.txt"))
    ("JWT_SECRET=" + (Read-SecretTrimmed "jwt_secret.txt"))
    ("REFRESH_TOKEN_PEPPER=" + (Read-SecretTrimmed "refresh_token_pepper.txt"))
    ("APP_TICKET_HMAC_KEYS={`"1`":`"" + (Read-SecretTrimmed "ticket_hmac_key_1.txt") + "`"}")
    "APP_TICKET_ACTIVE_KEY_VERSION=1"
)
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
$nl = [string][char]10
$envContent = ($lines -join $nl) + $nl
[System.IO.File]::WriteAllText($composeEnvPath, $envContent, $utf8NoBom)

$currentUser = [System.Security.Principal.WindowsIdentity]::GetCurrent().Name
& icacls $composeEnvPath /inheritance:r /grant:r "${currentUser}:(F)" | Out-Null

Write-Output "Starting CinePulse full demo stack (--profile full)..."
& docker compose -f $composeFile --profile full up -d --build
if ($LASTEXITCODE -ne 0) {
    exit $LASTEXITCODE
}

Write-Output "Waiting for frontend (http://localhost:5173) and backend health (http://localhost:5173/actuator/health)..."
$deadline = (Get-Date).AddMinutes(3)
$ready = $false
while ((Get-Date) -lt $deadline) {
    try {
        $resp = Invoke-WebRequest -Uri "http://localhost:5173/api/v1/cities" -UseBasicParsing -TimeoutSec 5
        if ($resp.StatusCode -eq 200) {
            $ready = $true
            break
        }
    }
    catch {
        Start-Sleep -Seconds 3
    }
}

if (-not $ready) {
    Write-Error "CinePulse full stack did not become ready on http://localhost:5173 within 3 minutes."
    exit 1
}

Write-Output "CinePulse demo is ready at http://localhost:5173 (Backend API at http://localhost:8080)."
