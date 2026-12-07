$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$composeFile = Join-Path (Resolve-Path (Join-Path $scriptDir "..")) "docker-compose.yml"

Write-Output "Stopping CinePulse containers..."
& docker compose -f $composeFile --profile full down
exit $LASTEXITCODE
