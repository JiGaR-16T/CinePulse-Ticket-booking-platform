param(
  [switch]$KeepVolumes
)

$ErrorActionPreference = 'Continue'

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = (Resolve-Path (Join-Path $scriptDir '..')).Path
$secretsDir = Join-Path $repoRoot 'infra\secrets'
$composeFile = Join-Path $repoRoot 'infra\docker-compose.yml'
$e2ePidFile = Join-Path $secretsDir '.e2e-pids.json'
$devPidFile = Join-Path $secretsDir '.dev-pids.json'

function Resolve-Docker {
  $cmd = Get-Command docker -ErrorAction SilentlyContinue
  if ($cmd) { return $cmd.Source }
  foreach ($candidate in @(
    "$env:ProgramFiles\Docker\Docker\resources\bin\docker.exe",
    "$env:LOCALAPPDATA\Programs\DockerDesktop\resources\bin\docker.exe"
  )) {
    if ($candidate -and (Test-Path $candidate)) { return $candidate }
  }
  return $null
}

function Stop-ProcessTree([int]$ProcessId) {
  if ($ProcessId -le 0) { return }
  if (Get-Process -Id $ProcessId -ErrorAction SilentlyContinue) {
    & taskkill /PID $ProcessId /T /F 2>$null | Out-Null
  }
}

foreach ($pf in @($e2ePidFile, $devPidFile)) {
  if (Test-Path $pf) {
    try {
      $pids = Get-Content -Raw $pf | ConvertFrom-Json
      if ($pids.backendPid) { Stop-ProcessTree ([int]$pids.backendPid) }
      if ($pids.frontendPid) { Stop-ProcessTree ([int]$pids.frontendPid) }
    } catch {}
    Remove-Item $pf -Force -ErrorAction SilentlyContinue
  }
}

foreach ($port in @(8080, 5173)) {
  $listeners = Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue
  foreach ($conn in $listeners) {
    $ownerPid = [int]$conn.OwningProcess
    $proc = Get-CimInstance Win32_Process -Filter "ProcessId=$ownerPid" -ErrorAction SilentlyContinue
    if ($proc -and ($proc.CommandLine -match 'CinePulse|cinepulse|vite\.js|spring-boot')) {
      Stop-ProcessTree $ownerPid
    }
  }
}

$dockerExe = Resolve-Docker
if ($dockerExe) {
  if ($KeepVolumes) {
    & $dockerExe compose -f $composeFile stop | Out-Null
  } else {
    & $dockerExe compose -f $composeFile down -v | Out-Null
  }
}

Write-Output 'CinePulse E2E stack stopped.'
