$ErrorActionPreference = "Stop"

# Stops all containers, wipes Docker volumes (PostgreSQL & Redis), and starts a fresh seeded demo stack.

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$composeFile = Join-Path (Resolve-Path (Join-Path $scriptDir "..")) "docker-compose.yml"

Write-Output "Resetting CinePulse demo volumes (postgres + redis)..."
& docker compose -f $composeFile --profile full down -v
if ($LASTEXITCODE -ne 0) {
    exit $LASTEXITCODE
}

& (Join-Path $scriptDir "start-demo.ps1")
exit $LASTEXITCODE
