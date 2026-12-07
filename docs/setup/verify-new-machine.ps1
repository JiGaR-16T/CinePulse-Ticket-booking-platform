<#
.SYNOPSIS
    Non-destructive CinePulse New-Machine Environment Verification Script.
.DESCRIPTION
    Checks all prerequisites needed on a Windows laptop to reproduce and continue
    CinePulse development from the verified Prompts #1-#21 baseline.
    Never prints secret values, never installs software, never modifies Git state,
    and never deletes or recreates Docker containers or volumes.
.PARAMETER RunDockerInfraCheck
    Optional switch to additionally validate docker compose config and check
    whether cinepulse Docker images are pulled locally.
#>
[CmdletBinding()]
param(
    [switch]$RunDockerInfraCheck
)

$ErrorActionPreference = "Continue"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = (Resolve-Path (Join-Path $scriptDir "..\..")).Path

$script:passCount = 0
$script:failCount = 0
$script:notConfiguredCount = 0

function Report-Pass([string]$Area, [string]$Message) {
    $script:passCount++
    Write-Host "[PASS]           [$Area] $Message" -ForegroundColor Green
}

function Report-Fail([string]$Area, [string]$Message) {
    $script:failCount++
    Write-Host "[FAIL]           [$Area] $Message" -ForegroundColor Red
}

function Report-NotConfigured([string]$Area, [string]$Message) {
    $script:notConfiguredCount++
    Write-Host "[NOT CONFIGURED] [$Area] $Message" -ForegroundColor Yellow
}

function Resolve-ToolPath([string]$CommandName, [string[]]$FallbackPaths) {
    $cmd = Get-Command $CommandName -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    foreach ($p in $FallbackPaths) {
        if ($p -and (Test-Path $p)) { return $p }
    }
    return $null
}

Write-Host "====================================================================="
Write-Host " CinePulse New-Machine Environment Readiness Verification"
Write-Host " Repo Root: $repoRoot"
Write-Host "====================================================================="

# 1. OS & PowerShell
$psVer = $PSVersionTable.PSVersion.ToString()
$osArch = [Environment]::Is64BitOperatingSystem
if ($osArch -and $PSVersionTable.PSVersion.Major -ge 5) {
    Report-Pass "OS/Shell" "Windows 64-bit, PowerShell $psVer"
} else {
    Report-Fail "OS/Shell" "Requires 64-bit Windows and PowerShell 5.1+ (found arch64=$osArch, PS=$psVer)"
}

# 2. Git & CRLF/LF settings
$gitPath = Resolve-ToolPath "git" @("C:\Program Files\Git\cmd\git.exe")
if ($gitPath) {
    $gitVer = (& $gitPath --version 2>&1) -join " "
    Report-Pass "Git" "$gitVer ($gitPath)"
    $gitTop = (& $gitPath -C $repoRoot rev-parse --show-toplevel 2>$null)
    if ($gitTop) {
        Report-Pass "Git Repo" "Repository top-level detected: $gitTop"
    } else {
        Report-Fail "Git Repo" "No .git repository detected at $repoRoot"
    }
} else {
    Report-Fail "Git" "git not found. Install Git for Windows from https://git-scm.com/download/win"
}

$bashPath = Resolve-ToolPath "bash" @("C:\Program Files\Git\usr\bin\bash.exe")
if ($bashPath) {
    Report-Pass "Bash" "Git Bash available at $bashPath"
} else {
    Report-NotConfigured "Bash" "bash.exe not on PATH (optional for .sh verification scripts; installed with Git for Windows)"
}

# 3. Java 21 & JAVA_HOME
$javaHomeProc = $env:JAVA_HOME
$javaHomeUser = [Environment]::GetEnvironmentVariable("JAVA_HOME", "User")
$javaHomeMach = [Environment]::GetEnvironmentVariable("JAVA_HOME", "Machine")
$effectiveJavaHome = if ($javaHomeProc) { $javaHomeProc } elseif ($javaHomeUser) { $javaHomeUser } else { $javaHomeMach }

if ($effectiveJavaHome -and (Test-Path (Join-Path $effectiveJavaHome "bin\javac.exe"))) {
    $homeSource = if ($javaHomeProc) { "Process" } elseif ($javaHomeUser) { "User" } else { "Machine" }
    Report-Pass "JAVA_HOME" "$homeSource JAVA_HOME=$effectiveJavaHome"
} else {
    Report-Fail "JAVA_HOME" "Valid JAVA_HOME pointing to a JDK 21 installation is not set (Process='$javaHomeProc', User='$javaHomeUser', Machine='$javaHomeMach')"
}

$javaExe = Resolve-ToolPath "java" @(
    $(if ($effectiveJavaHome) { Join-Path $effectiveJavaHome "bin\java.exe" } else { $null })
)
$javacExe = Resolve-ToolPath "javac" @(
    $(if ($effectiveJavaHome) { Join-Path $effectiveJavaHome "bin\javac.exe" } else { $null })
)
if ($javaExe -and $javacExe) {
    $javaVerLine = ((cmd /c "`"$javaExe`" -version 2>&1") | Select-Object -First 1)
    if ($javaVerLine -match '"21\.| 21\.') {
        Report-Pass "JDK 21" "$javaVerLine ($javaExe)"
    } else {
        Report-Fail "JDK 21" "Expected JDK 21, found: $javaVerLine ($javaExe)"
    }
} else {
    Report-Fail "JDK 21" "java/javac not found. Install Eclipse Adoptium Temurin 21 LTS from https://adoptium.net/"
}

# 4. Maven Wrapper files in repo
$mvnwCmd = Join-Path $repoRoot "backend\mvnw.cmd"
$wrapperProps = Join-Path $repoRoot "backend\.mvn\wrapper\maven-wrapper.properties"
if ((Test-Path $mvnwCmd) -and (Test-Path $wrapperProps)) {
    Report-Pass "Maven Wrapper" "Found backend\mvnw.cmd and maven-wrapper.properties (global mvn not required)"
} else {
    Report-Fail "Maven Wrapper" "Missing backend\mvnw.cmd or maven-wrapper.properties"
}

# 5. Node.js & npm
$nodeExe = Resolve-ToolPath "node" @("C:\Program Files\nodejs\node.exe")
$npmCmd = Resolve-ToolPath "npm" @("C:\Program Files\nodejs\npm.cmd")
if ($nodeExe -and $npmCmd) {
    $nodeVer = (& $nodeExe -v 2>&1).Trim()
    $npmVer = (& $npmCmd -v 2>&1).Trim()
    if ($nodeVer -match '^v2[2-9]\.|^v26\.') {
        Report-Pass "Node.js" "node $nodeVer, npm $npmVer ($nodeExe)"
    } else {
        Report-NotConfigured "Node.js" "Found node $nodeVer / npm $npmVer (project verified on v26.7.0 / npm 11.19.0)"
    }
} else {
    Report-Fail "Node.js" "node/npm not found. Install from https://nodejs.org/en/download"
}

# 6. WSL 2 & Docker Desktop / Compose
$wslExe = Resolve-ToolPath "wsl" @("$env:SystemRoot\System32\wsl.exe")
if ($wslExe) {
    $prevWslUtf8 = $env:WSL_UTF8
    $env:WSL_UTF8 = "1"
    $wslStatus = ((& $wslExe -l -v 2>&1 | Out-String) -replace "`0", "")
    $env:WSL_UTF8 = $prevWslUtf8
    if ($wslStatus -match '(?m)\b2\s*$') {
        Report-Pass "WSL 2" "WSL 2 distribution present"
    } else {
        Report-NotConfigured "WSL 2" "WSL found, but no WSL 2 distribution detected (run: wsl --install)"
    }
} else {
    Report-NotConfigured "WSL 2" "wsl.exe not found"
}

$dockerExe = Resolve-ToolPath "docker" @(
    "$env:ProgramFiles\Docker\Docker\resources\bin\docker.exe",
    "$env:LOCALAPPDATA\Programs\DockerDesktop\resources\bin\docker.exe"
)
if ($dockerExe) {
    $inPath = [bool](Get-Command docker -ErrorAction SilentlyContinue)
    $composeOut = (& $dockerExe compose version 2>&1) -join " "
    if ($LASTEXITCODE -eq 0) {
        if ($inPath) {
            Report-Pass "Docker CLI" "$composeOut ($dockerExe)"
        } else {
            Report-NotConfigured "Docker CLI" "Found $dockerExe ($composeOut), but 'docker' is not on current shell PATH"
        }
    } else {
        Report-Fail "Docker CLI" "docker found at $dockerExe, but 'docker compose version' failed: $composeOut"
    }

    $serverInfo = (& $dockerExe info --format "{{.ServerVersion}}|{{.MemTotal}}|{{.NCPU}}|{{.ClientInfo.Context}}" 2>&1)
    if ($LASTEXITCODE -eq 0) {
        $parts = ($serverInfo -join "").Trim() -split '\|'
        $memGiB = [math]::Round(([double]$parts[1]) / 1GB, 3)
        if ($memGiB -ge 1.8) {
            Report-Pass "Docker Daemon" "Server=$($parts[0]), Context=$($parts[3]), Mem=${memGiB}GiB, CPUs=$($parts[2])"
        } else {
            Report-NotConfigured "Docker Daemon" "Docker running (Mem=${memGiB}GiB), recommend >= 1.9 GiB for Testcontainers"
        }
    } else {
        Report-Fail "Docker Daemon" "Docker daemon is not responding (start Docker Desktop before running tests or Compose)"
    }
} else {
    Report-Fail "Docker CLI" "docker executable not found. Install Docker Desktop for Windows."
}

# 7. Repository & Local Configuration Files (never printing secrets)
$requiredTracked = @(
    "backend\pom.xml",
    "backend\src\main\resources\db\migration\common\V1__baseline.sql",
    "backend\src\main\resources\db\migration\common\V2__reference_roles.sql",
    "backend\src\main\resources\db\migration\dev\V100__dev_seed_data.sql",
    "frontend\package.json",
    "frontend\package-lock.json",
    "frontend\scripts\check-dto-types.mjs",
    "infra\docker-compose.yml",
    "infra\postgres\01-init-roles.sh",
    "infra\scripts\create-dev-secrets.ps1",
    "infra\scripts\dev-env.ps1",
    "research\bms_dbms.txt"
)
$missingTracked = $requiredTracked | Where-Object { -not (Test-Path (Join-Path $repoRoot $_)) }
if ($missingTracked.Count -eq 0) {
    Report-Pass "Repo Files" "All 12 core CinePulse repo files verified present"
} else {
    Report-Fail "Repo Files" "Missing expected files: $($missingTracked -join ', ')"
}

$secretNames = @(
    "postgres_password.txt",
    "migrator_password.txt",
    "app_password.txt",
    "role_manager_password.txt",
    "jwt_secret.txt",
    "refresh_token_pepper.txt",
    "ticket_hmac_key_1.txt"
)
$missingSecrets = $secretNames | Where-Object { -not (Test-Path (Join-Path $repoRoot "infra\secrets\$_")) }
if ($missingSecrets.Count -eq 0) {
    Report-Pass "Dev Secrets" "All 7 infra\secrets\*.txt files exist (contents not read)"
} else {
    Report-NotConfigured "Dev Secrets" "Missing: $($missingSecrets -join ', '). Run: .\infra\scripts\create-dev-secrets.ps1"
}

if (Test-Path (Join-Path $repoRoot "frontend\node_modules")) {
    Report-Pass "Frontend Deps" "frontend\node_modules present"
} else {
    Report-NotConfigured "Frontend Deps" "frontend\node_modules not installed yet. Run: cd frontend; npm ci"
}

if (Test-Path (Join-Path $repoRoot "frontend\.env")) {
    Report-Pass "Frontend .env" "frontend\.env present"
} else {
    Report-NotConfigured "Frontend .env" "frontend\.env not created (optional; template at frontend\.env.example)"
}

# 8. Optional Docker Compose Config & Pulled Images Check
if ($RunDockerInfraCheck -and $dockerExe) {
    $composeFile = Join-Path $repoRoot "infra\docker-compose.yml"
    $null = & $dockerExe compose -f $composeFile config -q 2>&1
    if ($LASTEXITCODE -eq 0) {
        Report-Pass "Compose Config" "infra\docker-compose.yml parsed cleanly"
    } else {
        Report-Fail "Compose Config" "docker compose config failed (ensure infra\secrets\*.txt exist first)"
    }

    foreach ($img in @("postgres:16-alpine", "redis:7-alpine")) {
        $imgId = (& $dockerExe images -q $img 2>$null)
        if ($imgId) {
            Report-Pass "Docker Image" "$img present locally"
        } else {
            Report-NotConfigured "Docker Image" "$img not pulled locally yet (run: docker compose -f infra/docker-compose.yml pull)"
        }
    }
}

Write-Host "====================================================================="
Write-Host " Summary: PASS=$($script:passCount) | NOT CONFIGURED=$($script:notConfiguredCount) | FAIL=$($script:failCount)"
Write-Host "====================================================================="

if ($script:failCount -gt 0) {
    exit 1
}
exit 0
