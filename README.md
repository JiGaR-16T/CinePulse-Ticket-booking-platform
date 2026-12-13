# CinePulse

CinePulse is a BookMyShow-inspired movie ticket booking platform (Web + Capacitor 8 Android app) built with React 19, Vite, TypeScript, Tailwind CSS v4, Java 21, Spring Boot 4.2.0, PostgreSQL 16, Redis 7, and Flyway 12.11.0.

> **Verification Policy:** Nothing is claimed as passing unless executed and observed in tool output.

## Repository Layout

```text
CinePulse/
├── backend/                  # Java 21 + Spring Boot 4.2.0 (Maven Wrapper)
│   ├── .mvn/wrapper/         # Official Apache Maven Wrapper 3.3.2 (Maven 3.9.9)
│   ├── mvnw / mvnw.cmd
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/cinepulse/
│       └── main/resources/
│           ├── application.yml
│           ├── application-dev.yml
│           ├── application-prod.yml
│           └── db/migration/{common,dev}/
├── frontend/                 # React 19 + Vite + TypeScript + Tailwind CSS v4
│   ├── .env.example
│   ├── package.json
│   └── src/
├── infra/                    # Docker Compose, PG16 init, secret & env scripts
├── research/                 # Read-only master research specification (bms_dbms.txt v2.14)
├── docs/progress/            # Progress, inspection, decisions, and compatibility reports
├── docs/setup/               # New-machine environment & verification guides
├── .editorconfig
├── .gitattributes
└── .gitignore
```

## Run the Full Stack (Docker Compose `--profile full`)

Run one command from the repository root to generate local secrets (`infra/secrets/`), build/start PostgreSQL 16, Redis 7, Spring Boot (`dev` profile, `PAYMENT_MODE=MOCK`, `WHATSAPP_MODE=MOCK`), and Nginx serving the React SPA with `/api/` reverse-proxied on `http://localhost:5173`:

```powershell
# Windows PowerShell
.\infra\scripts\start-demo.ps1
```

```bash
# Linux / macOS / Git Bash
./infra/scripts/start-demo.sh
```

- **Stop full stack (preserves database & Redis volumes):** `.\infra\scripts\stop-demo.ps1` (or `./infra/scripts/stop-demo.sh`)
- **Reset demo data (wipes volumes & re-seeds `dev` data):** `.\infra\scripts\reset-demo.ps1` (or `./infra/scripts/reset-demo.sh`)
- **Backup / restore PostgreSQL:** `.\infra\scripts\backup-db.ps1` and `.\infra\scripts\restore-db.ps1` (see [RUNBOOK.md](docs/RUNBOOK.md))
- **Note:** Default `docker compose -f infra/docker-compose.yml up -d` starts **only** `postgres` and `redis`; `--profile full` is required to include `backend` and `frontend`.

## Run Locally (Host Backend + Vite Dev)

Run one command from the repository root to start Postgres 16 + Redis 7 in Docker Compose, generate missing local DB/JWT/HMAC secrets into git-ignored `infra/secrets/`, start the Spring Boot backend (`dev` profile, `PAYMENT_MODE=MOCK`, `WHATSAPP_MODE=MOCK` on port `8080`), wait for `/actuator/health`, start Vite on `http://localhost:5173`, and print the URLs + demo logins:

```powershell
# Windows PowerShell
.\scripts\dev-up.ps1
```

```bash
# Git Bash / Linux / macOS
./scripts/dev-up.sh
```

Stop both dev servers and Docker Compose containers (preserving database volumes):

```powershell
# Windows PowerShell
.\scripts\dev-down.ps1
```

```bash
# Git Bash / Linux / macOS
./scripts/dev-down.sh
```

## Verification Commands

### Backend (`backend/`)
Requires JDK 21 on `JAVA_HOME` and Docker (Docker Desktop running on Windows) for Testcontainers (`PostgreSQL 16` and `Redis 7`). The Byte Buddy test agent (`byte-buddy-agent`) is configured portably inside `backend/pom.xml` via `maven-dependency-plugin` — pass **no** extra JVM `-DargLine` or test flags.

On Windows PowerShell:
```powershell
cd backend
.\mvnw.cmd -B clean verify
```
On Linux / macOS / Git Bash:
```bash
cd backend
./mvnw -B clean verify
```

### Frontend (`frontend/`)
```powershell
cd frontend
npm ci
npm run lint
npx tsc --noEmit
npm run test -- --run
npm run build
```

### Full-Stack Playwright E2E, Security & Concurrency Suites
- **Security Regression & System Concurrency ITs (`backend/`):**
  ```powershell
  cd backend
  .\mvnw.cmd -B test-compile failsafe:integration-test failsafe:verify "-Dit.test=SecurityRegressionIT,SystemConcurrencyAndConsistencyIT"
  ```
- **Playwright End-to-End Suite (Windows PowerShell):**
  ```powershell
  # 1. Start fresh Compose + backend (dev profile) + Vite proxy
  .\scripts\e2e-up.ps1
  # 2. Run main E2E scenarios (desktop 1280x800 + mobile 390x844)
  cd frontend
  npx playwright test --grep-invert "@hold-expiry|@whatsapp-test"
  # 3. Tear down
  cd ..
  .\scripts\e2e-down.ps1
  ```
  *(Bash equivalents: `./scripts/e2e-up.sh` and `./scripts/e2e-down.sh`.)*
- **Hold Expiry (`-HoldMinutes 1`) & WhatsApp TEST-Mode E2E:**
  ```powershell
  .\scripts\e2e-up.ps1 -HoldMinutes 1
  cd frontend; npx playwright test --grep "@hold-expiry"; cd ..; .\scripts\e2e-down.ps1
  ```

### Local Compose Migration (`dev` Profile — Requires Docker)
1. Generate local dev secrets (DB + JWT/HMAC/pepper, if not already present):
   ```powershell
   .\infra\scripts\create-dev-secrets.ps1
   ```
   (Git Bash: `./infra/scripts/create-dev-secrets.sh`)
2. Start PostgreSQL 16 + Redis 7:
   ```powershell
   docker compose -f infra/docker-compose.yml up -d --wait
   ```
3. Load environment variables into the current shell (secrets are never printed):
   ```powershell
   . .\infra\scripts\dev-env.ps1
   ```
   (Git Bash: `. infra/scripts/dev-env.sh`)
4. Start the backend with the `dev` profile to apply Flyway migrations (`common` + dev-only `V100__dev_seed_data.sql`) and run `DemoTicketBootstrapRunner`:
   ```powershell
   cd backend
   .\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=dev
   ```
   (Git Bash / Linux: `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`)

### Dev Demo Credentials & Reseeding (`dev` / `local` Profiles Only)
- **Admin login (`dev` only):** `admin@cinepulse.local` / `Admin@12345`
- **Customer login (`dev` only):** `aarav@cinepulse.local` / `User@12345` *(additional demo customers `diya@`, `rohan@`, `meera@`, `kabir@`, `ananya@cinepulse.local` use `User@12345`; all seeded accounts default `whatsapp_opt_in = FALSE`)*
- **Demo booking references (`aarav@cinepulse.local`):** `CP-DEMO-CONF-A01`, `CP-DEMO-CONF-B02` (`WELCOME20`), `CP-DEMO-ZERO-E01` (`₹0.00` via `FLAT100`), `CP-DEMO-VOID-D01` (`CANCELLED` + `VOIDED` pass + `PROCESSED` `MOCK` refund), `CP-DEMO-FAIL-C01`, `CP-DEMO-CANC-C02`, `CP-DEMO-TOUT-C03`, `CP-DEMO-EXPD-F01`.
- **Seed expiry & reseed note:** Showtimes and booking windows in `V100__dev_seed_data.sql` are generated relative to initial migration time (`today` + `5` days). When demo shows expire after ~1 week, wipe and reseed the local Postgres/Redis volumes:
  ```powershell
  docker compose -f infra/docker-compose.yml down -v
  docker compose -f infra/docker-compose.yml up -d --wait
  . .\infra\scripts\dev-env.ps1
  cd backend; .\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=dev
  ```

## Implemented Scope (Prompts #1–#24) & Operations Docs

- **Frontend (Prompts #15–#21):** Customer booking flow (city selector, catalog/search, movie detail, reviews, 7-day showtimes, interactive pan/zoom seat canvas, hold countdown, promo coupons, mock payment, QR ticket pass, bookings history, profile/offers/notifications/help) and full 19-module Admin Panel (analytics, users/roles, catalog/theatres/screens/seats/shows + batch cancel, bookings, payments, refunds + retry, QR camera + desk scanner, coupons, reviews, audit logs, CSV reports, WhatsApp monitor).
- **Android (Prompt #22):** Capacitor 8 (`com.cinepulse.app`) with Keystore refresh storage, hardware back button, status bar safe areas, camera QR scanner, and verified debug APK.
- **Verification & Release Readiness (Prompts #23–#24):** Playwright E2E suite, security regression & concurrency suites, 117-test traceability matrix ([test-traceability.md](docs/progress/test-traceability.md)), full-stack Docker Compose (`--profile full`), verified `prod` profile ([PRODUCTION-NOTES.md](docs/PRODUCTION-NOTES.md)), operations runbook ([RUNBOOK.md](docs/RUNBOOK.md)), release checklist ([RELEASE-CHECKLIST.md](docs/RELEASE-CHECKLIST.md)), known limitations ([KNOWN-LIMITATIONS.md](docs/KNOWN-LIMITATIONS.md)), and 24-prompt tracker ([tracker.md](docs/progress/tracker.md)).

### WhatsApp Sandbox (`TEST` Mode), TMDB Catalog & Firebase Push (Prompt #27)
- **Local Integration Secrets (`infra/secrets/integrations.env`):** Store `TMDB_API_KEY` (or `TMDB_READ_ACCESS_TOKEN`), `WHATSAPP_MODE=TEST`, `WHATSAPP_TEST_ENABLED=true`, `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_ACCESS_TOKEN`, `WHATSAPP_APP_SECRET`, `WHATSAPP_WEBHOOK_VERIFY_TOKEN`, and `FIREBASE_ENABLED=true` / `FIREBASE_CREDENTIALS_FILE` in git-ignored `infra/secrets/integrations.env`. `.\scripts\dev-up.ps1` loads this file automatically (`WHATSAPP_LIVE_ENABLED` remains `false`).
- **Compulsory WhatsApp & Fallback:** Registration (`POST /api/v1/users/register`) and checkout (`POST /api/v1/payments/simulate`) require a valid E.164 WhatsApp number and explicit consent. When Meta credentials are absent, CinePulse operates in `MOCK` preview mode.
- **TMDB Catalog Import:** Admins can import `region=IN` movies, backdrops, cast photos, and YouTube trailer links via `POST /api/v1/admin/catalog/import` (falls back cleanly to generated poster tiles offline).
- **Android Push Notifications (FCM):** Place `google-services.json` in `frontend/android/app/` (git-ignored) and set `FIREBASE_CREDENTIALS_FILE` for backend `FirebasePushDispatcher`.
- **Meta Sandbox Limit:** Meta's test environment limits outbound delivery to **5 pre-registered sandbox recipient phone numbers** in your Meta App Dashboard.

### YouPI PG V2 Self-Hosted UPI Integration
- **Default Safe Mode:** `YOUPI_ENABLED=false` (and `PAYMENT_MODE=MOCK`) by default so standalone dev and automated test suites continue using `MOCK_GATEWAY`.
- **Architecture:** Native Java `HttpClient` (`HttpYoupiGatewayClient`) and constant-time HMAC-SHA256 verification (`YoupiWebhookVerifier`) inside Spring Boot (`POST /api/v1/payments/youpi/create-order`, `GET /api/v1/payments/youpi/{paymentId}`, `POST /api/v1/webhooks/youpi`), paired with the `youpi.js` checkout modal on `PaymentPage` and `NEEDS_REFUND` / UTR visibility on `AdminPaymentsPage`.
- **Verification & Replay Protection:** Every webhook checks `X-Gateway-Signature` / `X-Gateway-Signature-V2` over raw request bytes, `X-Gateway-Timestamp` freshness, `X-Gateway-Delivery-Id` idempotency (`youpi_webhook_deliveries`), exact integer-paise amount & `INR` currency matching, and server-to-server confirmation (`GET /api/v1/payments/{id}`) before atomically confirming bookings. Webhooks arriving after hold expiry are never confirmed and are flagged as `NEEDS_REFUND`.
- **Local Manual Setup (`YouPI-PG/`):** Configure `YOUPI_ENABLED=true`, `YOUPI_API_URL=http://localhost:6100`, `YOUPI_PORTAL_URL=http://localhost:7000`, `YOUPI_MERCHANT_ID`, `YOUPI_MERCHANT_KEY`, `YOUPI_WEBHOOK_SECRET`, `YOUPI_CONFIRM_ON_OBSERVED=true` (keep secrets out of git), and set `VITE_YOUPI_ENABLED=true` + `VITE_YOUPI_PORTAL_URL=http://localhost:7000` in `frontend/.env.local`. Point your YouPI merchant webhook URL at `http://localhost:8080/api/v1/webhooks/youpi`.

### Troubleshooting
- **Expired demo shows (~7 days after initial seed):** Run `.\infra\scripts\reset-demo.ps1` (or `./infra/scripts/reset-demo.sh`) to wipe volumes and regenerate fresh future showtimes.
- **Port conflicts (`5173`, `8080`, `5432`, `6379`):** Ensure no leftover local Vite, Spring Boot, or local PostgreSQL/Redis services are bound to those ports before running `start-demo`.
- **`docker` not found in Windows PowerShell:** Ensure Docker Desktop's `resources\bin` directory is on `PATH` and Docker Desktop is running.
- **Database & Security Foundation (Prompts #1–#6):** Flyway `V1__baseline.sql` (30 tables, Section 8.8 triggers, 5-tier grants) + `V2__reference_roles.sql`, SCRAM-SHA-256 roles, RFC 9457 `GlobalExceptionHandler`, dual DataSource (`cinepulse_app` + `cinepulse_role_manager`), `FailFastModeValidator`, `RateLimiter`, `RedisGuard` (`redisSeatLock`), `RedisScripts`.
- **Authentication & User Profiles (Prompt #7 / #7.1):** HS256 JWT + `authz_version` immediate invalidation, web HttpOnly cookie + CSRF double-submit & mobile JSON auth, refresh token rotation + replay revocation, password reset flow, customer registration/profile, admin user/role management.
- **Catalog, Show Scheduling & Seat Layout (Prompts #8–#9):** Public discovery (`NOW_SHOWING`/`COMING_SOON` derivation, Redis fail-open catalog cache), admin catalog CRUD, show compatibility & `btree_gist` overlap protection, frozen tier prices, `seat-layout` (`AVAILABLE`/`HOLD`/`HELD_BY_ME`/`BOOKED`).
- **Seat Holds & Expiry Sweeper (Prompt #10):** `POST /api/v1/bookings/hold`, `PUT /api/v1/bookings/{id}/cancel-hold`, Redis `SET NX EX 600` + PostgreSQL global lock order fallback + pool-saturation shedding (`503`), `HoldExpiryScheduler` (`fn_release_expired_holds(100)`).
- **Coupons, Mock Payments, QR Tokens & Notification Outbox (Prompt #11 / #11.1):** Public `GET /api/v1/offers`, checkout `POST /api/v1/coupons/validate`, admin `/api/v1/admin/coupons`, `POST /api/v1/payments/simulate` (atomic 10-step `SUCCESS` + `FAILED`/`CANCELLED`/`TIMED_OUT` + `MOCK` zero-amount bookings), `GET /api/v1/payments/{id}`, `QrTokenService` (Approach A HMAC-SHA256 + key rotation), and transactional `IN_APP` + `WHATSAPP` outbox writer (`MOCK` & `TEST` modes). Coverage proof: [docs/progress/part-11-coverage.md](file:///c:/Users/ankus/CinePulse/docs/progress/part-11-coverage.md).
- **Post-Payment Booking Lifecycle, Cancellation, MOCK Refunds & Ticket Validation (Prompt #12):** Customer `GET /api/v1/bookings/{id}`, `GET /api/v1/bookings/user/me`, `GET /api/v1/bookings/{id}/ticket` (`VOIDED` pass & `BOX_OFFICE_PICKUP`), `PUT /api/v1/bookings/{id}/cancel` (`2h` cutoff, `INITIATED`-first `MockRefundProvider`, Test `#71` zero-amount rule), plus admin `/api/v1/admin/bookings`, `/api/v1/admin/refunds` + `/{id}/retry`, `/api/v1/admin/tickets/validate`, `/api/v1/admin/tickets/manual-verify`, and idempotent `PUT /api/v1/admin/shows/{id}/cancel`.
- **Notifications, WhatsApp Outbox, Signed Webhooks, Sequential Reconciler & Admin Monitor (Prompts #13–#14):** Customer `GET /api/v1/notifications/me` and `PATCH /api/v1/notifications/{id}/read`; `MetaWhatsAppClient` (`TEST` mode Meta Cloud API `text` + 8-var `template`, finite timeouts, zero `MOCK` network calls); `OutboxWorker` + `LeaseRecoveryJob`; public CORS-disabled rate-limited `GET`/`POST /api/v1/webhooks/whatsapp` (raw-byte HMAC-SHA256 verification, 413 cap, synchronous `audit_logs` `WHATSAPP_WEBHOOK_EVENT` persistence before `200`, `500` on DB error); Java `WhatsAppWebhookReconciler` (one-event-at-a-time deterministic reconciliation, 9-state forward-only transitions, `#72–#82`); and `GET /api/v1/admin/notifications` (5 separated metrics, zero `lease_token`/secrets) + `POST /api/v1/admin/notifications/{id}/retry` (reconciliation-first, `confirmDuplicateRisk`, monotonic sequence).
- **Reviews, Admin Operations, Fan-Out-Safe Analytics & CSV Export (Prompt #15):** Public/customer `GET`/`POST`/`PUT`/`DELETE /api/v1/movies/{id}/reviews` (trigger-only `movies.rating`/`votes_count`, email privacy, cache eviction), admin review moderation (`GET`/`DELETE /api/v1/admin/reviews` + `ADMIN_REVIEW_DELETE` audit), `GET /api/v1/admin/payments` (`MOCK` ledger), sanitized `GET /api/v1/admin/audit-logs`, fan-out-safe CTE `GET /api/v1/admin/dashboard/stats`, `GET /api/v1/admin/reports/{shows-revenue,occupancy,export}` (BOM-free RFC 4180 UTF-8 CSV with single-`'` formula neutralization), and verified 100% Section 7 REST API endpoint parity (`SpecSection7EndpointCoverageIT`).
- **Dev Seed Migration & Active Ticket Bootstrap (Prompt #16):** Dev-only `V100__dev_seed_data.sql` (`8` cities, `24` movies [`20`+`2`+`2`], `72` cast rows, `12` theatres, `26` screens x `96` seats, `> 60` shows incl. cross-midnight, `4` active coupons, `36` trigger-synced reviews, full scenario matrix `CP-DEMO-*`) plus idempotent `@Profile("dev | local") DemoTicketBootstrapRunner` generating real HMAC-signed `ACTIVE` `M_TICKET` passes while keeping `common` / `prod` strictly isolated.


## Android (Capacitor 8 — `com.cinepulse.app`)

CinePulse wraps the same React SPA in Capacitor 8 (`server.androidScheme: 'https'`, WebView origin `https://localhost`).

### Prerequisites
- **JDK 21** on `JAVA_HOME`
- **Node.js >= 22 LTS** & `npm ci` in `frontend/`
- **Android Studio / Android SDK**: Compile & Target API `36`, Min API `24` (Android 7.0+), Android SDK Platform-Tools (`adb`)

### Debug Builds (`CAP_ENV=debug` Only)
1. **Android Emulator (default):**
   ```powershell
   cd frontend
   $env:VITE_API_BASE_URL = 'http://10.0.2.2:8080/api/v1'
   npm run android:debug
   ```
2. **Physical USB Device (`adb reverse`):**
   ```powershell
   adb reverse tcp:8080 tcp:8080
   cd frontend
   $env:VITE_API_BASE_URL = 'http://localhost:8080/api/v1'
   npm run android:debug
   ```
3. **Physical Device over Wi-Fi (LAN IP):**
   - Temporarily add `<domain includeSubdomains="false"><YOUR_LAN_IP></domain>` inside `frontend/android/app/src/debug/res/xml/network_security_config.xml` (do not commit personal LAN IPs).
   - Build with `$env:VITE_API_BASE_URL = 'http://<YOUR_LAN_IP>:8080/api/v1'` and `npm run android:debug`.

Debug builds enable `android.allowMixedContent` / `server.cleartext` strictly under `CAP_ENV=debug` and `src/debug/AndroidManifest.xml` for `10.0.2.2`, `localhost`, and `127.0.0.1`.

### Release HTTPS Policy & Static Verification
- Release APKs forbid cleartext traffic (`usesCleartextTraffic="false"`, `allowMixedContent: false`, `cleartext: false`) and ship **zero** debug network security XML.
- Release builds fail at Vite build time unless `VITE_API_BASE_URL` begins with `https://`:
  ```powershell
  cd frontend
  $env:VITE_API_BASE_URL = 'https://api.example.com/api/v1'
  npm run android:release:check
  ```
- Install a debug APK on an attached device/emulator:
  ```powershell
  adb install -r frontend/android/app/build/outputs/apk/debug/app-debug.apk
  ```
- For Play Store distribution, generate an upload keystore offline (never commit `*.jks`/`*.keystore` files) and configure `signingConfigs.release` via local environment properties before running `.\gradlew.bat bundleRelease`.

### Mobile Security & Honest Limitation
- Access tokens remain strictly in JS memory; only the rotating refresh token is stored in Android Keystore AES-GCM storage (`@aparajita/capacitor-secure-storage@8.0.1`) via `/api/v1/mobile/auth/{login,refresh,logout}`.
- **Honest Limitation:** Checking the WebView `Origin` (`https://localhost`) on `/api/v1/mobile/auth/**` blocks browser XSS origins, but HTTP `Origin` headers alone cannot cryptographically attest a genuine unmodified APK binary (Play Integrity / SafetyNet attestation is outside scope; mobile session security relies on refresh-token rotation, reuse/replay revocation, and Keystore storage).
