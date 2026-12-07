param(
  [int]$HoldMinutes = 10,
  [ValidateSet('MOCK', 'TEST')]
  [string]$WhatsappMode = 'MOCK',
  [string]$WhatsappGraphBaseUrl = '',
  [string]$WhatsappGraphApiVersion = 'v22.0',
  [string]$WhatsappPhoneNumberId = '',
  [string]$WhatsappAccessToken = '',
  [string]$WhatsappAppSecret = '',
  [string]$WhatsappVerifyToken = '',
  [switch]$SkipReset
)

$ErrorActionPreference = 'Stop'

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = (Resolve-Path (Join-Path $scriptDir '..')).Path
$secretsDir = Join-Path $repoRoot 'infra\secrets'
$backendDir = Join-Path $repoRoot 'backend'
$frontendDir = Join-Path $repoRoot 'frontend'
$composeFile = Join-Path $repoRoot 'infra\docker-compose.yml'
$pidFile = Join-Path $secretsDir '.e2e-pids.json'
$backendOutLog = Join-Path $secretsDir 'e2e-backend.log'
$backendErrLog = Join-Path $secretsDir 'e2e-backend.err.log'
$frontendOutLog = Join-Path $secretsDir 'e2e-frontend.log'
$frontendErrLog = Join-Path $secretsDir 'e2e-frontend.err.log'

function Resolve-Tool([string]$Name, [string[]]$Fallbacks) {
  $cmd = Get-Command $Name -ErrorAction SilentlyContinue
  if ($cmd) { return $cmd.Source }
  foreach ($candidate in $Fallbacks) {
    if ($candidate -and (Test-Path $candidate)) { return $candidate }
  }
  throw "Required tool '$Name' was not found on PATH."
}

function Test-PortOpen([int]$Port) {
  $client = New-Object System.Net.Sockets.TcpClient
  try {
    $iar = $client.BeginConnect('127.0.0.1', $Port, $null, $null)
    if (-not $iar.AsyncWaitHandle.WaitOne(350)) { return $false }
    $client.EndConnect($iar)
    return $true
  } catch {
    return $false
  } finally {
    $client.Dispose()
  }
}

$dockerExe = Resolve-Tool 'docker' @(
  "$env:ProgramFiles\Docker\Docker\resources\bin\docker.exe",
  "$env:LOCALAPPDATA\Programs\DockerDesktop\resources\bin\docker.exe"
)
$npmCmd = Resolve-Tool 'npm' @("$env:ProgramFiles\nodejs\npm.cmd")

if (-not $env:JAVA_HOME) {
  $jdkCandidate = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot'
  if (Test-Path $jdkCandidate) {
    $env:JAVA_HOME = $jdkCandidate
    $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
  }
}

# 1. Idempotent stop of any prior dev/e2e servers
& (Join-Path $scriptDir 'e2e-down.ps1') -KeepVolumes:$SkipReset | Out-Null

# 2. Generate local dev secrets once (never printed)
& (Join-Path $repoRoot 'infra\scripts\create-dev-secrets.ps1') | Out-Null

# 3. Fresh PostgreSQL 16 + Redis 7 volumes so seed dates are fresh
if (-not $SkipReset) {
  & $dockerExe compose -f $composeFile down -v | Out-Null
}
& $dockerExe compose -f $composeFile up -d --wait | Out-Null
if ($LASTEXITCODE -ne 0) {
  throw 'Docker Compose failed to start postgres/redis cleanly.'
}

# 4. Load env vars into process scope without printing secrets
. (Join-Path $repoRoot 'infra\scripts\dev-env.ps1') | Out-Null
$env:SPRING_PROFILES_ACTIVE = 'dev'
$env:PAYMENT_MODE = 'MOCK'
$env:WHATSAPP_MODE = $WhatsappMode
$env:WHATSAPP_TEST_ENABLED = if ($WhatsappMode -eq 'TEST') { 'true' } else { 'false' }
$env:WHATSAPP_LIVE_ENABLED = 'false'
$env:CINEPULSE_BOOKING_HOLD_MINUTES = "$HoldMinutes"
if ($WhatsappGraphBaseUrl) { $env:WHATSAPP_GRAPH_BASE_URL = $WhatsappGraphBaseUrl }
if ($WhatsappGraphApiVersion) { $env:WHATSAPP_GRAPH_API_VERSION = $WhatsappGraphApiVersion }
if ($WhatsappPhoneNumberId) { $env:WHATSAPP_PHONE_NUMBER_ID = $WhatsappPhoneNumberId }
if ($WhatsappAccessToken) { $env:WHATSAPP_ACCESS_TOKEN = $WhatsappAccessToken }
if ($WhatsappAppSecret) { $env:WHATSAPP_APP_SECRET = $WhatsappAppSecret }
if ($WhatsappVerifyToken) { $env:WHATSAPP_VERIFY_TOKEN = $WhatsappVerifyToken }

# 5. Start backend on port 8080
if (Test-Path $backendOutLog) { Remove-Item $backendOutLog -Force -ErrorAction SilentlyContinue }
if (Test-Path $backendErrLog) { Remove-Item $backendErrLog -Force -ErrorAction SilentlyContinue }
$backendProc = Start-Process `
  -FilePath 'cmd.exe' `
  -ArgumentList '/c', "mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=dev `"-Dspring-boot.run.arguments=--cinepulse.booking.hold-minutes=$HoldMinutes --cinepulse.security.login-rate-limit-per-minute=100`"" `
  -WorkingDirectory $backendDir `
  -WindowStyle Hidden `
  -RedirectStandardOutput $backendOutLog `
  -RedirectStandardError $backendErrLog `
  -PassThru
$backendPid = $backendProc.Id

$backendUp = $false
for ($i = 0; $i -lt 90; $i++) {
  try {
    $health = Invoke-RestMethod -Uri 'http://127.0.0.1:8080/actuator/health' -TimeoutSec 2
    if ($health.status -eq 'UP') {
      $backendUp = $true
      break
    }
  } catch {}
  if (-not (Get-Process -Id $backendPid -ErrorAction SilentlyContinue) -and -not (Test-PortOpen 8080)) {
    $errTail = if (Test-Path $backendErrLog) { (Get-Content $backendErrLog -Tail 25) -join "`n" } else { '' }
    $outTail = if (Test-Path $backendOutLog) { (Get-Content $backendOutLog -Tail 25) -join "`n" } else { '' }
    throw "Backend exited before /actuator/health became UP.`n$outTail`n$errTail"
  }
  Start-Sleep -Seconds 2
}
if (-not $backendUp) {
  throw 'Timed out waiting for http://127.0.0.1:8080/actuator/health. Check infra\secrets\e2e-backend.log.'
}

# 6. Start frontend Vite dev server (with /api proxy to :8080)
if (Test-Path $frontendOutLog) { Remove-Item $frontendOutLog -Force -ErrorAction SilentlyContinue }
if (Test-Path $frontendErrLog) { Remove-Item $frontendErrLog -Force -ErrorAction SilentlyContinue }
$frontendProc = Start-Process `
  -FilePath 'cmd.exe' `
  -ArgumentList '/c', 'npm run dev -- --host localhost --port 5173 --strictPort' `
  -WorkingDirectory $frontendDir `
  -WindowStyle Hidden `
  -RedirectStandardOutput $frontendOutLog `
  -RedirectStandardError $frontendErrLog `
  -PassThru
$frontendPid = $frontendProc.Id

$frontendUp = $false
for ($i = 0; $i -lt 30; $i++) {
  try {
    $resp = Invoke-WebRequest -Uri 'http://localhost:5173' -UseBasicParsing -TimeoutSec 2
    if ($resp.StatusCode -ge 200 -and $resp.StatusCode -lt 400) {
      $frontendUp = $true
      break
    }
  } catch {}
  Start-Sleep -Seconds 1
}
if (-not $frontendUp) {
  throw 'Timed out waiting for http://127.0.0.1:5173. Check infra\secrets\e2e-frontend.log.'
}

@{
  backendPid = $backendPid
  frontendPid = $frontendPid
} | ConvertTo-Json | Set-Content -Path $pidFile -Encoding UTF8

Write-Output "E2E stack UP: Frontend=http://127.0.0.1:5173 Backend=http://127.0.0.1:8080 HoldMinutes=$HoldMinutes WhatsappMode=$WhatsappMode"
