$ErrorActionPreference = 'Stop'

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = (Resolve-Path (Join-Path $scriptDir '..')).Path
$secretsDir = Join-Path $repoRoot 'infra\secrets'
$backendDir = Join-Path $repoRoot 'backend'
$frontendDir = Join-Path $repoRoot 'frontend'
$composeFile = Join-Path $repoRoot 'infra\docker-compose.yml'
$pidFile = Join-Path $secretsDir '.dev-pids.json'
$backendOutLog = Join-Path $secretsDir 'dev-backend.log'
$backendErrLog = Join-Path $secretsDir 'dev-backend.err.log'
$frontendOutLog = Join-Path $secretsDir 'dev-frontend.log'
$frontendErrLog = Join-Path $secretsDir 'dev-frontend.err.log'

function Resolve-Tool([string]$Name, [string[]]$Fallbacks) {
  $cmd = Get-Command $Name -ErrorAction SilentlyContinue
  if ($cmd) { return $cmd.Source }
  foreach ($candidate in $Fallbacks) {
    if ($candidate -and (Test-Path $candidate)) { return $candidate }
  }
  throw "Required tool '$Name' was not found. See docs/setup/NEW_MACHINE_SETUP.md."
}

function Test-PortOpen([int]$Port) {
  $conns = Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue
  return [bool]($conns -and $conns.Count -gt 0)
}

$dockerExe = Resolve-Tool 'docker' @(
  "$env:ProgramFiles\Docker\Docker\resources\bin\docker.exe",
  "$env:LOCALAPPDATA\Programs\DockerDesktop\resources\bin\docker.exe"
)

if (-not $env:JAVA_HOME -or -not (Test-Path (Join-Path $env:JAVA_HOME 'bin\java.exe'))) {
  $userJavaHome = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'User')
  $machJavaHome = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'Machine')
  if ($userJavaHome -and (Test-Path (Join-Path $userJavaHome 'bin\java.exe'))) {
    $env:JAVA_HOME = $userJavaHome
  } elseif ($machJavaHome -and (Test-Path (Join-Path $machJavaHome 'bin\java.exe'))) {
    $env:JAVA_HOME = $machJavaHome
  } else {
    $jdkDir = Get-ChildItem 'C:\Program Files\Eclipse Adoptium\jdk-21*' -Directory -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($jdkDir) {
      $env:JAVA_HOME = $jdkDir.FullName
    }
  }
}
if (-not $env:JAVA_HOME -or -not (Test-Path (Join-Path $env:JAVA_HOME 'bin\java.exe'))) {
  throw 'JAVA_HOME pointing to JDK 21 is required. See docs/setup/NEW_MACHINE_SETUP.md.'
}
if ($env:PATH -notlike "*$($env:JAVA_HOME)\bin*") {
  $env:PATH = "$($env:JAVA_HOME)\bin;$env:PATH"
}

$npmCmd = Resolve-Tool 'npm' @("$env:ProgramFiles\nodejs\npm.cmd")

# 1. Generate local DB + 3 app secrets once into git-ignored infra\secrets\*.txt (never printed)
& (Join-Path $repoRoot 'infra\scripts\create-dev-secrets.ps1') | Out-Null

# 2. Start PostgreSQL 16 + Redis 7 and wait until healthy
& $dockerExe compose -f $composeFile up -d --wait | Out-Null
if ($LASTEXITCODE -ne 0) {
  throw 'Docker Compose failed to start postgres/redis cleanly.'
}

# 3. Load env vars into process scope cleanly without printing secrets
. (Join-Path $repoRoot 'infra\scripts\dev-env.ps1') | Out-Null
$env:SPRING_PROFILES_ACTIVE = 'dev'
$env:PAYMENT_MODE = 'MOCK'
$env:WHATSAPP_MODE = 'MOCK'
$env:WHATSAPP_TEST_ENABLED = 'false'

# Load optional external integration secrets (TMDB, Meta WhatsApp TEST mode, Firebase)
$integrationsEnv = Join-Path $secretsDir 'integrations.env'
if (Test-Path $integrationsEnv) {
  Get-Content $integrationsEnv | ForEach-Object {
    $line = $_.Trim()
    if (-not $line -or $line.StartsWith('#')) { return }
    $idx = $line.IndexOf('=')
    if ($idx -gt 0) {
      $key = $line.Substring(0, $idx).Trim()
      $val = $line.Substring($idx + 1).Trim().Trim('"').Trim("'")
      if ($key -and $val -and $val -ne 'UNKNOWN') {
        [Environment]::SetEnvironmentVariable($key, $val, 'Process')
      }
    }
  }
}
# LIVE WhatsApp mode is permanently disabled in dev/demo configuration
$env:WHATSAPP_LIVE_ENABLED = 'false'

$backendPid = $null
$frontendPid = $null
if (Test-Path $pidFile) {
  try {
    $prev = Get-Content -Raw $pidFile | ConvertFrom-Json
    $backendPid = $prev.backendPid
    $frontendPid = $prev.frontendPid
  } catch {}
}

# 4. Start backend on port 8080 if not already listening
if (-not (Test-PortOpen 8080)) {
  if (Test-Path $backendOutLog) { Remove-Item $backendOutLog -Force -ErrorAction SilentlyContinue }
  if (Test-Path $backendErrLog) { Remove-Item $backendErrLog -Force -ErrorAction SilentlyContinue }
  $backendProc = Start-Process `
    -FilePath 'cmd.exe' `
    -ArgumentList '/c', 'mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=dev' `
    -WorkingDirectory $backendDir `
    -WindowStyle Hidden `
    -RedirectStandardOutput $backendOutLog `
    -RedirectStandardError $backendErrLog `
    -PassThru
  $backendPid = $backendProc.Id
}

# 5. Wait for /actuator/health -> UP
$backendUp = $false
for ($i = 0; $i -lt 60; $i++) {
  try {
    $health = Invoke-RestMethod -Uri 'http://127.0.0.1:8080/actuator/health' -TimeoutSec 2
    if ($health.status -eq 'UP') {
      $backendUp = $true
      break
    }
  } catch {}
  if ($backendPid) {
    $procCheck = Get-Process -Id $backendPid -ErrorAction SilentlyContinue
    if (-not $procCheck -and -not (Test-PortOpen 8080)) {
      $errTail = if (Test-Path $backendErrLog) { (Get-Content $backendErrLog -Tail 25) -join "`n" } else { '' }
      $outTail = if (Test-Path $backendOutLog) { (Get-Content $backendOutLog -Tail 25) -join "`n" } else { '' }
      throw "Backend exited before /actuator/health became UP.`n$outTail`n$errTail"
    }
  }
  Start-Sleep -Seconds 2
}
if (-not $backendUp) {
  throw "Timed out waiting for http://127.0.0.1:8080/actuator/health. Check infra\secrets\dev-backend.log."
}

# 6. Start frontend dev server on port 5173 if not already listening
if (-not (Test-Path (Join-Path $frontendDir 'node_modules'))) {
  Push-Location $frontendDir
  try {
    & $npmCmd ci | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'npm ci failed in frontend/.' }
  } finally {
    Pop-Location
  }
}

if (-not (Test-PortOpen 5173)) {
  if (Test-Path $frontendOutLog) { Remove-Item $frontendOutLog -Force -ErrorAction SilentlyContinue }
  if (Test-Path $frontendErrLog) { Remove-Item $frontendErrLog -Force -ErrorAction SilentlyContinue }
  $frontendProc = Start-Process `
    -FilePath 'cmd.exe' `
    -ArgumentList '/c', 'npm run dev' `
    -WorkingDirectory $frontendDir `
    -WindowStyle Hidden `
    -RedirectStandardOutput $frontendOutLog `
    -RedirectStandardError $frontendErrLog `
    -PassThru
  $frontendPid = $frontendProc.Id
}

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
  throw 'Timed out waiting for http://localhost:5173. Check infra\secrets\dev-frontend.log.'
}

@{
  backendPid = $backendPid
  frontendPid = $frontendPid
} | ConvertTo-Json | Set-Content -Path $pidFile -Encoding UTF8

Write-Output 'Frontend URL  : http://localhost:5173'
Write-Output 'Backend API   : http://localhost:8080'
Write-Output 'Admin Login   : admin@cinepulse.local / Admin@12345'
Write-Output 'Customer Login: aarav@cinepulse.local / User@12345'
