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

### 2.1 Active Now (Prompts #1–#5 / Docker Compose / Spring Boot `dev` Startup)

| Variable | Loaded by `dev-env.ps1`? | Example / Dev Value | Consumed By |
|---|---|---|---|
| `DB_URL` | Yes | `jdbc:postgresql://127.0.0.1:5432/cinepulse_db` | `application.yml` (`spring.datasource.url` & `spring.flyway.url`) |
| `DB_USER` | Yes | `cinepulse_app` | `application.yml` (`spring.datasource.username` — least-privilege runtime role) |
| `DB_PASSWORD` | Yes *(from `app_password.txt`)* | `<generated 64-char hex>` | `application.yml` (`spring.datasource.password`) |
| `FLYWAY_USER` | Yes | `cinepulse_migrator` | `application.yml` (`spring.flyway.user` — schema owner) |
| `FLYWAY_PASSWORD` | Yes *(from `migrator_password.txt`)* | `<generated 64-char hex>` | `application.yml` (`spring.flyway.password`) |
| `ROLE_MANAGER_DB_URL` | Yes | `jdbc:postgresql://127.0.0.1:5432/cinepulse_db` | Secondary DataSource / Prompt #6 role management (`fn_admin_change_user_role`) |
| `ROLE_MANAGER_DB_USER` | Yes | `cinepulse_role_manager` | Secondary role-manager role |
| `ROLE_MANAGER_DB_PASSWORD` | Yes *(from `role_manager_password.txt`)* | `<generated 64-char hex>` | Secondary role-manager password |
| `REDIS_HOST` | Yes | `127.0.0.1` *(or `localhost`)* | Redis 7 host (`application.yml` wiring scheduled in Prompt #6; until then override `SPRING_DATA_REDIS_HOST` if non-default) |
| `REDIS_PORT` | Yes | `6379` | Redis 7 port (`SPRING_DATA_REDIS_PORT` override if non-default before Prompt #6) |
| `SPRING_PROFILES_ACTIVE` | Optional CLI flag `-Dspring-boot.run.profiles=dev` | `dev` (or `prod`) | Selects `application-dev.yml` (`common` + `dev` Flyway locations) vs `application-prod.yml` (`common` only) |

### 2.2 Placeholder Variables Defined for Prompt #6+ (`infra/.env.example`)

These exist as commented or default placeholders in `infra/.env.example` and are **not** required to pass Prompts #1–#5 tests:

| Variable | Placeholder / Default | Future Role (Prompt #6+) |
|---|---|---|
| `PAYMENT_MODE` | `MOCK` | Safe payment simulation mode |
| `WHATSAPP_MODE` | `MOCK` | Safe WhatsApp simulation mode |
| `WHATSAPP_TEST_ENABLED` | `false` | Test webhook guard |
| `WHATSAPP_LIVE_ENABLED` | `false` | Live WhatsApp guard |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173,https://localhost,http://localhost` | Vite dev + Capacitor 8 Android WebView origins |
| `JWT_SECRET` | *(commented, min 256-bit)* | Server-only JWT signing secret |
| `REFRESH_TOKEN_PEPPER` | *(commented, min 256-bit)* | Server-only refresh-token pepper |
| `APP_TICKET_HMAC_KEYS` | *(commented JSON map `{"1":""}`)* | Versioned HMAC keys for ticket QR verification |
| `APP_TICKET_ACTIVE_KEY_VERSION` | `1` | Active ticket HMAC key version |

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

## 4. Frontend Environment Variables (`frontend/.env.example`)

| Variable | Example Value | Purpose |
|---|---|---|
| `VITE_API_BASE_URL` | `http://localhost:8080/api/v1` | Base REST API URL consumed by Vite frontend (`VITE_*` prefix only; never put server secrets here) |
