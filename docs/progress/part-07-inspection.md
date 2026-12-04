# CinePulse — Prompt #7 Step 0 Precheck & Step 1 Workspace Inspection

**Date:** 2026-12-04  
**Host OS / Shell:** Windows (`Windows_NT`, Build `26300`), Windows PowerShell `5.1.26100.9818`

---

## 1. Step 0 Precheck Results

| Check | Command | Outcome | Counts |
|---|---|---|---|
| Backend build & tests | `.\mvnw.cmd -B clean verify` | **PASSED** (`exit 0`) | Surefire `32/32` (7 classes), Failsafe `70/70` (16 classes) — `102/102`, `0` failures/errors/skipped |
| Frontend lint, test & build | `npm run lint`, `npm run test -- --run`, `npm run build` | **PASSED** (`exit 0`) | `1/1` test, `23` Vite modules |

- Carried-over open questions from `docs/progress/decisions.md`:
  1. `C13` (`fn_reconcile_next_whatsapp_webhook` in Java `WhatsAppWebhookReconciler`).
  2. Coupon usage retention on `CONFIRMED -> CANCELLED`.
  3. Whether `BEFORE INSERT` triggers should also be added on `show_seats` / `coupons` beyond Section 8.8 `BEFORE UPDATE`.
  4. Ephemeral dev `.env` handling for `JWT_SECRET`, `REFRESH_TOKEN_PEPPER`, `APP_TICKET_HMAC_KEYS` alongside `dev-env.ps1`.

---

## 2. Existing Security, User, Role & Schema Inspection

### 2.1 Existing Java Security & Foundation Classes
- `com.cinepulse.config`: `AppProperties`, `TicketHmacKeysConverter`, `FailFastModeValidator`, `DataSourceConfig` (primary `cinepulse_app` + `roleManagerDataSource` / `roleManagerJdbcTemplate`), `CoreBeansConfig`, `CorsConfig` (`webCorsConfigurationSource()`, `mobileCorsConfigurationSource()`, primary `corsConfigurationSource()`), `OpenApiConfig`, `ObservabilityConfig`, `SecurityConfig` (temporary default-deny baseline).
- `com.cinepulse.common`: `ApiException` hierarchy (`BadRequest`, `Unauthorized`, `Forbidden`, `NotFound`, `Conflict`, `Gone`, `TooManyRequests`, `ServiceUnavailable`), `GlobalExceptionHandler`, `RequestCorrelationFilter`, `AuditService`, `IdempotencyKeyValidator`, `RedisKeys`, `RedisScripts`, `RedisGuard`, `RateLimiter`, `TicketDeliveryMode`.
- `com.cinepulse.user`: `Role`, `User`, `RoleRepository`, `UserRepository`.
- `com.cinepulse.auth`: `package-info.java` only (no classes yet).
- Existing test coverage: `ArchitectureTest` (6), `FailFastModeValidatorTest` (14), `ErrorModelWebMvcTest` (4), `SecurityBaselineWebMvcTest` (3), `LoggingSecretsTest` (1), `ContextLoadsTest` (1), `DependencyCompatibilityTest` (3), plus 16 Failsafe `*IT` classes (70 tests).

### 2.2 `users`, `roles`, Allowed Values & `fn_register_customer` (`V1__baseline.sql`)
- **`roles` (`id`, `name VARCHAR(32) NOT NULL UNIQUE`, `description VARCHAR(255)`):**
  - `V2__reference_roles.sql` seeds ONLY `USER` and `ADMIN`.
  - `cinepulse_app` holds `SELECT` only; `REVOKE ALL ON roles_id_seq`.
- **`users`:**
  - `ticket_mode`: `VARCHAR(24) NOT NULL DEFAULT 'M_TICKET' CHECK (ticket_mode IN ('M_TICKET', 'BOX_OFFICE_PICKUP'))`.
  - `fb_preference`: `BOOLEAN NOT NULL DEFAULT TRUE`.
  - `whatsapp_opt_in`: `BOOLEAN NOT NULL DEFAULT FALSE`, `whatsapp_number VARCHAR(20)`, `whatsapp_opted_in_at TIMESTAMPTZ`, `whatsapp_consent_source VARCHAR(64)` (spec Section 4.4 line 446 specifies `'PROFILE_SETTINGS'`; `chk_usr_wa_consent` enforces `(whatsapp_opt_in = FALSE) OR (whatsapp_number IS NOT NULL AND whatsapp_opted_in_at IS NOT NULL)`).
  - `authz_version`: `BIGINT NOT NULL DEFAULT 1 CHECK (authz_version >= 1)`, guarded by `trg_users_protect_version` blocking `DELETE`, `id`/`email`/`created_at` mutation, and `authz_version` decrements.
  - `cinepulse_app` grants: `SELECT` + `UPDATE (name, password, phone, whatsapp_number, whatsapp_opt_in, whatsapp_opted_in_at, whatsapp_consent_source, ticket_mode, fb_preference, is_active, authz_version, updated_at)`; zero `INSERT`/`DELETE`; zero access to `users_id_seq`.
- **`fn_register_customer(p_name, p_email, p_password_hash, p_phone DEFAULT NULL)`:**
  - Validates trimmed `p_name` `2..120`, normalizes `email = LOWER(BTRIM(p_email))` matching `^[^@\s]+@[^@\s]+\.[^@\s]+$`, validates `p_password_hash` matching `^\$2[aby]\$12\$[./A-Za-z0-9]{53}$` (exact cost 12 BCrypt), resolves `USER` role internally, inserts with `ticket_mode='M_TICKET'`, `fb_preference=TRUE`, `is_active=TRUE`, `authz_version=1`, and returns `(user_id, name, email, role_name, ticket_mode, created_at)`.
- **`fn_admin_change_user_role(p_actor_admin_id, p_target_user_id, p_new_role_name, p_reason DEFAULT NULL)`:**
  - Locks `(actor, target)` in ascending `id` order, blocks self-role modification, revalidates actor active `ADMIN` status, bumps `authz_version`, appends `ADMIN_USER_ROLE_CHANGE` to `audit_logs`, executable **exclusively** by `cinepulse_role_manager`.

### 2.3 Password Policy Comparison (Spec vs Prompt #7)
- Spec Section 4.4 (`line 183`) & Section 4.5 (`line 198`) require `password >= 8 chars` (while Section 4.4 `line 179` strength hint notes `8+ chars, uppercase, number`).
- Prompt #7 specifies `8 to 72 bytes (BCrypt limit), at least one letter and one digit; BCrypt strength 12`.
- Decision: enforce **8 chars minimum, <= 72 UTF-8 bytes (strict BCrypt boundary), at least 1 letter and 1 digit**, with `BCryptPasswordEncoder(BCryptVersion.$2A, 12)` (`strength=12`). Documented in `docs/progress/decisions.md`.
