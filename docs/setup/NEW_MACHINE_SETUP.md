# CinePulse — New Windows Machine Setup Guide (Prompts #1–#21)

Follow these steps **in exact order** on the new Windows 10/11 (64-bit) laptop after cloning `https://github.com/JiGaR-16T/CinePulse-Ticket-booking-platform.git`.

> **Important Rule:** Before switching laptops, commit and push all work in Git on the old laptop. Do **NOT** copy `.m2`, `node_modules`, `backend/target`, `frontend/dist`, `infra/secrets/*.txt`, or Docker volumes from the old laptop. Everything below cleanly restores every dependency and verifies the full Prompts #1–#21 baseline (backend + seed data + complete React web application).

---

## Step 1 — Verify Hardware Virtualization & Enable WSL 2

Docker Desktop with Linux containers (`postgres:16-alpine`, `redis:7-alpine`, Testcontainers) requires WSL 2.

1. Confirm BIOS/UEFI **Hardware Virtualization** (Intel VT-x / AMD-V) is enabled.
2. Open **PowerShell as Administrator** and run:
   ```powershell
   wsl --install
   ```
   *(If WSL 2 is already installed, run `wsl --update` and `wsl --set-default-version 2`.)*
3. Reboot if prompted, finish Ubuntu Linux first-time UNIX username/password setup if a console opens, then confirm:
   ```powershell
   wsl -l -v
   ```
   Expected: default version `2` and a WSL 2 distro (e.g., `Ubuntu` version `2`).

---

## Step 2 — Install Git for Windows

1. Download from: https://git-scm.com/download/win (or `winget install --id Git.Git -e --source winget`).
2. Keep defaults (Git Credential Manager included, OpenSSL included, checkout Windows-style / commit Unix-style). Repo `.gitattributes` automatically enforces `LF` on `*.sh` and `CRLF` on `*.cmd` / `*.bat`.
3. Configure identity on the new machine:
   ```powershell
   git config --global user.name "<Your Name>"
   git config --global user.email "<Your Email>"
   ```
4. Verify in your cloned repo directory (e.g. `cd <path>\CinePulse`):
   ```powershell
   git --version
   git status --short
   ```
   Expected: Git `>= 2.40` (current machine: `2.54.0.windows.1`), clean working tree on your pushed branch (`main`).

---

## Step 3 — Install Eclipse Adoptium Temurin JDK 21 (LTS)

1. Download **JDK 21 - LTS** (Windows `x64` `.msi` installer) from: https://adoptium.net/
2. During `.msi` installation, enable:
   - **Add to PATH**
   - **Set JAVA_HOME variable** (recommended, for User or System)
3. Open a **new** PowerShell window and verify:
   ```powershell
   echo $env:JAVA_HOME
   java -version
   javac -version
   ```
   If `$env:JAVA_HOME` is empty, set your User `JAVA_HOME` once (adjust directory name if patch version differs):
   ```powershell
   $jdkDir = (Get-ChildItem 'C:\Program Files\Eclipse Adoptium\jdk-21*' -Directory | Select-Object -First 1).FullName
   [Environment]::SetEnvironmentVariable('JAVA_HOME', $jdkDir, 'User')
   ```
   Open a fresh PowerShell window before running `.\mvnw.cmd`.
4. **Do NOT install standalone Maven (`mvn`).** The repo uses `backend/mvnw.cmd` (`wrapper 3.3.2` -> `Maven 3.9.9`).

---

## Step 4 — Install Node.js & npm

1. Download the official Windows `.msi` installer from: https://nodejs.org/en/download (tested exact version on current host: `Node.js v26.7.0` / `npm 11.19.0`; match `v26.x` so `package-lock.json` `lockfileVersion: 3` installs identically).
2. Restart your shell and verify:
   ```powershell
   node -v
   npm -v
   ```

---

## Step 5 — Install & Configure Docker Desktop for Windows

1. Download from: https://desktop.docker.com/win/main/amd64/Docker%20Desktop%20Installer.exe (docs/store: https://docs.docker.com/desktop/setup/install/windows-install/).
2. During installation, select **Use WSL 2 instead of Hyper-V**.
3. Start **Docker Desktop**, sign in if required by policy, and wait until the engine status is green (**Docker Desktop running**).
4. **Verify Docker CLI & WSL 2 Memory:**
   ```powershell
   docker --version
   docker compose version
   docker run --rm hello-world
   ```
   - Ensure Docker Desktop exposes at least **~2 GiB RAM** (`1.915 GiB` verified sufficient for the sequential Testcontainers + Compose stack; `4 GiB+` recommended if running backend + frontend + containers simultaneously).
   - **File Sharing Check:** Docker Compose mounts `infra/postgres/01-init-roles.sh` and `infra/secrets/*.txt` from your cloned repo path. If your repo sits on a drive/path Docker prompts to share, allow access in **Docker Desktop -> Settings -> Resources -> File Sharing**.

---

## Step 6 — Install Optional Editor / AI IDE

- **Antigravity IDE:** Sign in with your new laptop's Antigravity account and open the cloned CinePulse folder.
- **Visual Studio Code (optional):** https://code.visualstudio.com/download (`code` CLI). Repo already contains `.vscode/settings.json`.
- **Do NOT install yet (unless starting Prompt #22 Capacitor Android APK):** Standalone PostgreSQL, standalone Redis, MySQL, Android Studio, Gradle, or `@capacitor/*` packages. (When executing Prompt #22 later, you will install Android Studio + Android SDK / Platform-Tools + `ANDROID_HOME`.)

---

## Step 7 — Restore Local Ignored Files & Secrets (Required Before Running Compose or Spring Boot)

These files are intentionally gitignored and **not** in GitHub:

1. Generate the local DB role and cryptographic secret files (`infra/secrets/*.txt`):
   ```powershell
   .\infra\scripts\create-dev-secrets.ps1
   ```
   Creates `postgres_password.txt`, `migrator_password.txt`, `app_password.txt`, `role_manager_password.txt`, `jwt_secret.txt`, `refresh_token_pepper.txt`, and `ticket_hmac_key_1.txt` with random 32-byte hex secrets and restricted Windows user ACLs.
2. *(Optional for IDE/Compose reference)* Copy env templates if needed by external tools (keep out of Git):
   - Copy `frontend/.env.example` -> `frontend/.env` (defaults to `VITE_API_BASE_URL=/api/v1`, routing browser requests through Vite's same-origin `/api` proxy to `http://localhost:8080` so auth/CSRF cookies work cleanly).
   - For Spring Boot `dev` runs, dot-source `.\infra\scripts\dev-env.ps1` which reads `infra/secrets/*.txt` into memory (`DB_*`, `FLYWAY_*`, `ROLE_MANAGER_DB_*`, `REDIS_*`, `JWT_SECRET`, `REFRESH_TOKEN_PEPPER`, `APP_TICKET_HMAC_KEYS`, `APP_TICKET_ACTIVE_KEY_VERSION`) without writing plaintext secrets to `.env`.

---

## Step 8 — Install Project Dependencies & Run Full Verification

Run all four checks in order from the repo root:

### 8.1 Pre-flight Machine Check
```powershell
.\docs\setup\verify-new-machine.ps1
```
*(Run with `-RunDockerInfraCheck` if you also want it to test Compose config / `hello-world`.)*

### 8.2 Pull Docker Images & Verify Local Infrastructure (`a–j` Check)
```powershell
docker compose -f infra/docker-compose.yml pull
.\infra\scripts\verify-infra.ps1
```
Expected: Checks **a through j** all print `[PASS]`, `postgres:16-alpine` and `redis:7-alpine` healthy, `scram-sha-256`, `pg_trgm`/`btree_gist`/`pgcrypto`, three least-privilege roles verified.

### 8.3 Backend Dependency Download + Full Unit & PostgreSQL 16 Testcontainers Suite
```powershell
cd backend
.\mvnw.cmd -B clean verify
```
Expected on first run: downloads Maven `3.9.9` (`wrapper 3.3.2`) and Maven Central artifacts (`~186.5 MB+`), pulls `testcontainers/ryuk:0.14.0` if absent, then runs:
- **Surefire:** all unit, ArchUnit, validation, security, notification, and pricing tests pass (`79/79` at Prompt #21).
- **Failsafe:** all PostgreSQL 16 + Redis 7 Testcontainers `*IT` suites pass (`199/199` at Prompt #21; `278/278` combined, `0` failures).

### 8.4 Frontend Clean Install, Typecheck, Lint, Test & Production Build
```powershell
cd ..\frontend
npm ci
npx tsc -b --noEmit
npm run lint
npm run test -- --run
npm run build
```
Expected: `npm ci` installs cleanly from `package-lock.json` (`349` packages, including `jsqr`, `msw`, and `axe-core`); TypeScript & ESLint pass with `0` errors; Vitest passes all `18` test files (`72/72` tests); `tsc -b && vite build` builds `dist/` cleanly.

### 8.5 *(Optional)* Seeded `dev` Profile Backend + OpenAPI DTO Parity Check
From repo root with Compose running (`docker compose -f infra/docker-compose.yml up -d --wait`):
```powershell
. .\infra\scripts\dev-env.ps1
cd backend
.\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=dev
```
Wait for `Started CinepulseApplication` (runs Flyway `V1`, `V2`, and `V100__dev_seed_data.sql` plus `DemoTicketBootstrapRunner`), verify `http://127.0.0.1:8080/actuator/health` returns `UP`, then in a second terminal run the live OpenAPI DTO sync check:
```powershell
cd frontend
$env:OPENAPI_URL = 'http://127.0.0.1:8080/v3/api-docs'
npm run gen:types-check
```
Expected: `Zero OpenAPI DTO schema drift detected` (`129` OpenAPI schemas / `142` TS DTO types at Prompt #21). Stop the Spring Boot process with `Ctrl+C` when done.

---

## Step 9 — Ready for Prompt #22 (Capacitor Android APK)

Once Steps 1–8 pass and `verify-new-machine.ps1` reports zero `FAIL`s, the new laptop reproduces the complete **Prompts #1–#21** baseline (`backend` + `dev` seed data + full customer & admin web frontend). To continue to Prompt #22, install Android Studio + Android SDK / Platform-Tools and set `ANDROID_HOME`.
