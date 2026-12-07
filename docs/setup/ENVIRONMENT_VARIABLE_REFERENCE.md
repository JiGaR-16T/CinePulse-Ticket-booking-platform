# CinePulse — Environment Variable & Local Secrets Reference

> **Security Policy:** Never commit real passwords, `.env` files, or `infra/secrets/*.txt`. This reference documents **only variable names, roles, defaults, and generation mechanisms** observed in the repository.

---

## 1. Machine-Level System / User Environment Variables

| Variable | Scope | Current Machine Value / Format | Purpose | Required Now? |
|---|---|---|---|---|
| `JAVA_HOME` | User (or System) | `C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot` *(adjust patch folder on new machine)* | Required by `backend/mvnw.cmd` | **YES** |
| `PATH` | System + User | Must include `%JAVA_HOME%\bin`, `Git\cmd`, `nodejs\`, and `Docker\...\resources\bin` | Allows PowerShell / IDE terminals to resolve `java`, `git`, `node`, `npm`, `docker` | **YES** |
| `ANDROID_HOME` / `ANDROID_SDK_ROOT` | User | *(Present for `platform-tools` on old host; unused by backend/frontend now)* | Required only in later Capacitor 8 Android build phase | **Later** |

---

## 2. Backend & Infrastructure Environment Variables (`infra/.env.example` & `infra/scripts/dev-env.ps1`)

Source templates: `infra/.env.example`, `infra/scripts/dev-env.ps1`, `infra/scripts/dev-env.sh`, `backend/src/main/resources/application.yml`.

### 2.1 Active for Local Compose & Spring Boot `dev` Startup (`dev-env.ps1` / `dev-env.sh`)

| Variable | Loaded by `dev-env.ps1`? | Example / Dev Value | Consumed By |
|---|---|---|---|
| `DB_URL` | Yes | `jdbc:postgresql://127.0.0.1:5432/cinepulse_db` | `application.yml` (`spring.datasource.url` & `spring.flyway.url`) |
| `DB_USER` | Yes | `cinepulse_app` | `application.yml` (`spring.datasource.username` — least-privilege runtime role) |
| `DB_PASSWORD` | Yes *(from `app_password.txt`)* | `<generated 64-char hex>` | `application.yml` (`spring.datasource.password`) |
| `FLYWAY_USER` | Yes | `cinepulse_migrator` | `application.yml` (`spring.flyway.user` — schema owner) |
| `FLYWAY_PASSWORD` | Yes *(from `migrator_password.txt`)* | `<generated 64-char hex>` | `application.yml` (`spring.flyway.password`) |
| `ROLE_MANAGER_DB_URL` | Yes | `jdbc:postgresql://127.0.0.1:5432/cinepulse_db` | Secondary DataSource / `AdminRoleService` (`fn_admin_change_user_role`) |
| `ROLE_MANAGER_DB_USER` | Yes | `cinepulse_role_manager` | Secondary role-manager role |
| `ROLE_MANAGER_DB_PASSWORD` | Yes *(from `role_manager_password.txt`)* | `<generated 64-char hex>` | Secondary role-manager password |
| `REDIS_HOST` | Yes | `127.0.0.1` *(or `localhost`)* | `application.yml` (`spring.data.redis.host`) |
| `REDIS_PORT` | Yes | `6379` | `application.yml` (`spring.data.redis.port`) |
| `JWT_SECRET` | Yes *(from `jwt_secret.txt`)* | `<generated 64-char hex>` | `application.yml` (`cinepulse.security.jwt-secret`, >= 32 bytes) |
| `REFRESH_TOKEN_PEPPER` | Yes *(from `refresh_token_pepper.txt`)* | `<generated 64-char hex>` | `application.yml` (`cinepulse.security.refresh-token-pepper`, >= 32 bytes) |
| `APP_TICKET_HMAC_KEYS` | Yes *(from `ticket_hmac_key_1.txt`)* | `{"1":"<generated 64-char hex>"}` | `application.yml` (`cinepulse.security.ticket-hmac-keys`) |
| `APP_TICKET_ACTIVE_KEY_VERSION` | Yes | `1` | `application.yml` (`cinepulse.security.ticket-active-key-version`) |
| `SPRING_PROFILES_ACTIVE` | Optional CLI flag `-Dspring-boot.run.profiles=dev` | `dev` (or `prod`) | Selects `application-dev.yml` (`common` + `dev` Flyway locations) vs `application-prod.yml` (`common` only) |

### 2.2 Optional / Mode Override Variables (`infra/.env.example` & `application.yml`)

| Variable | Default | Purpose |
|---|---|---|
| `PAYMENT_MODE` | `MOCK` | Enforced `MOCK`-only payment simulation (`FailFastModeValidator`) |
| `WHATSAPP_MODE` | `MOCK` | Safe WhatsApp simulation mode (`MOCK` or `TEST`) |
| `WHATSAPP_TEST_ENABLED` | `false` | Meta developer sandbox guard |
| `WHATSAPP_LIVE_ENABLED` | `false` | Permanently `false` (`FailFastModeValidator` fails if `true`) |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173,https://localhost,http://localhost` | Vite dev + Capacitor 8 Android WebView origins |
| `HOLD_RATE_LIMIT_PER_MINUTE` | `20` | Customer `POST /bookings/hold` per-minute rate limit |
| `HOLD_SWEEP_FIXED_DELAY_MS` | `30000` | `HoldExpiryScheduler` fixed delay (ms) |
| `HOLD_SWEEP_BATCH_SIZE` | `100` | Batch size passed to `fn_release_expired_holds` |
| `HOLD_SWEEP_ENABLED` | `true` | Enables/disables `HoldExpiryScheduler` |
| `DB_POOL_SHED_THRESHOLD` | `0.85` | Hikari utilization ceiling before 503 shedding when `redisSeatLock` is OPEN |

### 2.3 Optional Meta Cloud API Vars (Only for External WhatsApp `TEST` Mode)

Default `WHATSAPP_MODE=MOCK` performs zero outbound calls and needs none of these. If running non-mock Meta Graph sandbox (`WHATSAPP_MODE=TEST`, `WHATSAPP_TEST_ENABLED=true`):

| Variable | Default | Purpose |
|---|---|---|
| `WHATSAPP_GRAPH_API_VERSION` | `""` | Meta Graph API version (e.g., `v21.0`) |
| `WHATSAPP_PHONE_NUMBER_ID` | `""` | Meta Cloud API sender phone-number ID (server-only) |
| `WHATSAPP_ACCESS_TOKEN` | `""` | Meta Graph API bearer token (server-only) |
| `WHATSAPP_VERIFY_TOKEN` | `""` | Webhook GET verification handshake token (server-only) |
| `WHATSAPP_APP_SECRET` | `""` | Meta App Secret for `X-Hub-Signature-256` verification (server-only) |
| `WHATSAPP_GRAPH_BASE_URL` | `https://graph.facebook.com` | Overridable Graph API base URL |
| `WHATSAPP_USE_TEMPLATE` | `false` | Whether to send template payloads vs text messages |
| `WHATSAPP_TEMPLATE_NAME` | `cinepulse_booking_confirmed_v1` | Approved Meta template name |

---

## 3. Docker Compose Secret Files (`infra/secrets/`)

Mounted into container `/run/secrets/*` by `infra/docker-compose.yml` during **first-boot** database initialization (`01-init-roles.sh`):

| File | PostgreSQL Role / Purpose | Generator |
|---|---|---|
| `infra/secrets/postgres_password.txt` | `postgres` superuser (bootstrap & `pg_isready`) | `.\infra\scripts\create-dev-secrets.ps1` |
| `infra/secrets/migrator_password.txt` | `cinepulse_migrator` (`FLYWAY_PASSWORD`) | `.\infra\scripts\create-dev-secrets.ps1` |
| `infra/secrets/app_password.txt` | `cinepulse_app` (`DB_PASSWORD`) | `.\infra\scripts\create-dev-secrets.ps1` |
| `infra/secrets/role_manager_password.txt` | `cinepulse_role_manager` (`ROLE_MANAGER_DB_PASSWORD`) | `.\infra\scripts\create-dev-secrets.ps1` |

> **Rotation Caveat (`infra/README.md`):** `01-init-roles.sh` runs **only** on an empty `cinepulse_pgdata` volume. Regenerating secret files after `cinepulse_pgdata` exists requires resetting volumes (`docker compose -f infra/docker-compose.yml down -v`) or updating passwords with `ALTER ROLE ...` inside PostgreSQL.

---

## 4. Frontend & Tooling Environment Variables (`frontend/.env.example`)

| Variable | Example Value | Purpose |
|---|---|---|
| `VITE_API_BASE_URL` | `/api/v1` | Base REST API URL consumed by Vite frontend (`VITE_*` prefix only; `/api/v1` uses Vite dev proxy for same-origin cookies) |
| `OPENAPI_URL` | `http://127.0.0.1:8080/v3/api-docs` | Used locally by `npm run gen:types-check` against a running `dev` backend |
