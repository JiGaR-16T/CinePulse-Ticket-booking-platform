# CinePulse — Architectural & Tooling Decisions Log

## Prompt #1 Decisions

1. **Workspace Root & Research Spec Location**
   - Workspace root is `C:\Users\ankus\CinePulse` (no nested `CinePulse\CinePulse`).
   - The read-only research specification (`v2.14 Final — Research Handoff`) remains at `research/bms_dbms.txt` per Revised Prompt #1 and user instruction (not duplicated into `docs/research/`).
   - Progress and compatibility reports live under `docs/progress/`.

2. **Build Tool & Maven Wrapper Bootstrap**
   - Global `mvn` is not installed on the host.
   - Per user approval, the official Apache Maven Wrapper (`maven-wrapper-distribution` `3.3.2` `bin`) was downloaded from Maven Central (`repo.maven.apache.org`) and configured in `backend/.mvn/wrapper/maven-wrapper.properties` with Apache Maven `3.9.9`.

3. **Host OS & Shell Notes (Windows)**
   - Host OS: `Windows_NT` (Windows PowerShell 5.1).
   - Backend commands use `mvnw.cmd` instead of `./mvnw`.
   - `.gitattributes` preserves `* text=auto`, `*.sh text eol=lf`, and `*.cmd` / `*.bat` `text eol=crlf` so shell scripts remain LF-normalized for Linux/Docker containers.
   - Host `Machine` `JAVA_HOME` is currently set to `C:\Program Files\Eclipse Adoptium\jdk-21.0.13.1-hotspot`, whereas the installed directory is `C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot` (which is on Machine `PATH`). Fix `Machine` `JAVA_HOME` to `jdk-21.0.13.10002-hotspot` before running `mvnw.cmd` in fresh shells without setting `$env:JAVA_HOME`.

4. **Spring Boot 4.2.0 Modular Starters & Package Updates**
   - Resolved directly against `spring-boot-dependencies:4.2.0` BOM on Maven Central:
     - WebMVC starter: `spring-boot-starter-webmvc` (test: `spring-boot-starter-webmvc-test`, `@AutoConfigureMockMvc` in `org.springframework.boot.webmvc.test.autoconfigure`).
     - OAuth2 Resource Server: `spring-boot-starter-security-oauth2-resource-server` (`spring-boot-starter-oauth2-resource-server` is marked deprecated in Boot 4.2.0).
     - Flyway PostgreSQL module: `org.flywaydb:flyway-database-postgresql` (managed `12.11.0`).
     - Jackson 3 (`tools.jackson.databind.json.JsonMapper` at `3.1.8`) replaces Jackson 2 `ObjectMapper`.
     - Testcontainers `2.0.5` artifact IDs: `org.testcontainers:testcontainers-junit-jupiter` and `org.testcontainers:testcontainers-postgresql`.
     - Resilience4j: `io.github.resilience4j:resilience4j-spring-boot4:2.4.0`.
     - WireMock: `org.wiremock:wiremock-standalone:3.13.2` (latest non-beta 3.x release; 4.x is currently `4.0.0-beta.*`).
     - ArchUnit: `com.tngtech.archunit:archunit-junit5:1.5.1` (verified working with Boot 4.2.0's JUnit Jupiter `6.1.3`).
   - Test-only profile `foundation-smoke` (`backend/src/test/resources/application-foundation-smoke.yml`) excludes Boot 4's modular JDBC/DataSource, Flyway, Hibernate/JPA, Data JPA, and Data Redis + Health Contributor auto-configurations so the context and `/actuator/health` smoke test start without PostgreSQL or Redis.

5. **Frontend & Tooling Versions**
   - Accepted Node.js `v26.7.0` and npm `11.19.0` per user approval.
   - `typescript` pinned to `~6.0.3` (instead of `7.0.2`) because `typescript-eslint@8.74.0` declares `peerDependencies: { typescript: ">=4.8.4 <6.1.0" }`.
   - `react-router-dom@7.18.7` selected as standard React Router v7 DOM package (while noting `react-router@8.5.3` also exists on npm).
   - Capacitor 8 is **not** installed in Prompt #1; all 6 pinned versions were verified to exist on npm.

6. **Git Repository Scope**
   - No `.git` folder exists in `C:\Users\ankus\CinePulse`; `git rev-parse --show-toplevel` currently points to parent directory `C:/Users/ankus`. Recommend running `git init` inside `C:\Users\ankus\CinePulse` before committing.

## Prompt #2 Decisions

1. **Docker & Runtime Verification Status**
   - Docker Engine / Docker Compose v2 is **not installed** on the host (`where.exe docker` not found; `C:\Program Files\Docker` absent).
   - Consequently, `docker compose -f infra/docker-compose.yml config` and runtime checks `a–j` (`verify-infra.sh` / `verify-infra.ps1`) are **NOT EXECUTED** and deferred until Docker Desktop / Docker Engine is installed.
   - All static checks (`bash -n`, PowerShell AST `Parser::ParseFile`, LF line-ending check, secret generation, `git check-ignore`, and `git status --ignored -- infra/secrets`) were executed and passed.

2. **Host Shells & Cross-Platform Scripts**
   - Primary shell used: Windows PowerShell 5.1 (`Windows_NT`); Git Bash (`C:\Program Files\Git\usr\bin\bash.exe`) was used to validate `.sh` syntax (`bash -n`) and set executable permissions (`chmod +x`).
   - Provided both `.sh` (LF endings) and `.ps1` equivalents for `create-dev-secrets` and `verify-infra`.

3. **Secret Handling Mechanism**
   - `infra/docker-compose.yml` mounts four Compose file-based secrets (`postgres_password.txt`, `migrator_password.txt`, `app_password.txt`, `role_manager_password.txt`) into `/run/secrets/*` on `postgres`.
   - `create-dev-secrets.ps1` uses `.NET` `System.Security.Cryptography.RandomNumberGenerator` (32 random bytes, 64 hex chars) with restricted Windows ACL (`icacls` current user only); `create-dev-secrets.sh` uses `openssl rand -hex 32` with `chmod 600`. Neither overwrites existing files or prints secret values.
   - `01-init-roles.sh` implements `read_secret NAME` supporting both `${NAME}_FILE` (Docker Compose secrets) and plain `${NAME}` env vars (Testcontainers), unsets `PGHOST` for local Unix socket superuser access, and passes passwords into `psql` via `-v` variables + `format('%L', :'...')` + `\gexec`.

4. **Redis Configuration**
   - Configured `redis:7-alpine` bound to `127.0.0.1:6379` with `redis-server --maxmemory 256mb --maxmemory-policy noeviction` and persistent `/data` volume (`cinepulse_redisdata`) so refresh-token hashes survive restarts and seat-lock / token keys are never silently evicted.

5. **`pg_hba` & Auth Policy**
   - `POSTGRES_INITDB_ARGS: "--auth-host=scram-sha-256 --auth-local=scram-sha-256"` paired with session `SET password_encryption = 'scram-sha-256'` ensures SCRAM-SHA-256 for both role creation and TCP/local `pg_hba` rules. Actual `pg_hba_file_rules` inspection in check `b` remains **NOT EXECUTED** until Docker runs.

## Prompt #3 Decisions

1. **In-Place V1 Editing Policy**
   - `V1__baseline.sql` is edited in place across Prompts #3, #4 (functions, triggers, function ACLs appended below the banner), and #5 (narrowing `show_seats` and `coupons` `UPDATE` column grants per `-- K1`). The project has no released database yet; databases are recreated cleanly via `docker compose down -v` or fresh Testcontainers.

2. **Correction C1 (`coupons` Global Usage Check)**
   - Added `CONSTRAINT chk_coupons_used_le_limit CHECK (used_count <= usage_limit)` to `coupons` in `V1__baseline.sql` (reconciling spec Section 8.5 DDL with Section 8.8C).

3. **Prompt #3 Database & Testcontainers Execution Status**
   - Docker Engine / Docker Compose v2 remains unavailable on the host. Therefore, all Testcontainers integration tests (`SchemaMigrationIT`, `ConstraintCatalogIT`, `GrantMatrixIT`, `ViewIT`, `ReferenceDataIT`, `InitScriptIT`) are compiled and verified syntactically, while runtime execution of `*IT` and Compose `dev`-profile migration are **NOT EXECUTED** until Docker is available.

## Prompt #4 Decisions

1. **Open Item C13 (`fn_reconcile_next_whatsapp_webhook`):**
   - Verified across all 2,719 lines of `research/bms_dbms.txt`: `fn_reconcile_next_whatsapp_webhook` is mentioned only in prose at line 591 (Section 6.9) and has **no** `CREATE FUNCTION` DDL in Section 8.5 or 8.6. Not invented here; webhook reconciliation will be implemented in Java (`WhatsAppWebhookReconciler`) in a later prompt.

2. **Approved SQL Compatibility & Test Corrections:**
   - **Duplicate `LANGUAGE plpgsql` Removal:** Removed the duplicate trailing `LANGUAGE plpgsql` on 5 trigger functions (`fn_sync_movie_rating`, `fn_protect_successful_payment`, `fn_enforce_full_refund_invariant`, `fn_protect_ticket_lifecycle`, `fn_protect_booking_financials`) while keeping one `LANGUAGE plpgsql` declaration in each header so PostgreSQL 16 parses them cleanly.
   - **Test `#71` Zero-Amount Cancellation Rule:** Kept `refunds.amount CHECK (amount > 0)` and `fn_enforce_full_refund_invariant()`'s `v_pay_amount <= 0.00` guard unchanged. Test `#71` verifies zero-amount booking cancellation (`ticket -> VOIDED`, `show_seats -> AVAILABLE`, `booking -> CANCELLED`, zero `refunds` rows created, and attempted `0.00` refund insert rejected); supplemental `Test #71-SUPP` verifies positive-amount `INITIATED -> PROCESSED` refund equality.
   - **Last Active Admin Protection (`fn_admin_change_user_role`):** Verified `fn_admin_change_user_role` locks `(actor, target)` in ascending `id` order, blocks self-demotion (`p_actor_admin_id = p_target_user_id`), and revalidates actor active `ADMIN` status post-lock — preventing concurrent role changes from removing the last active administrator. (Account deactivation `is_active = false` is a separate `cinepulse_app` service flow, outside `fn_admin_change_user_role`.)

3. **Legal-Transition Fixture Rule (`FixtureBuilder`):**
   - `FixtureBuilder` creates bookings/payments/tickets strictly through legal transitions (`HOLD` -> `payment PENDING` -> `payment SUCCESS` -> `booking CONFIRMED` -> `show_seats BOOKED` -> `ticket ACTIVE`) so fixtures remain compatible when Prompt #5 adds lifecycle triggers.

4. **Prompt #4 Runtime Execution Status:**
   - Docker remains unavailable on this host; all Prompt #3 and Prompt #4 `*IT` test classes are compiled and statically checked, while their PostgreSQL 16 Testcontainers runtime executions remain **NOT EXECUTED**.




## Prompt #5 Decisions

1. **K1 Narrowed Column-Level `UPDATE` Grants (Staying Inside Group A `19/4/2/4/1`):**
   - `show_seats`: `SELECT, INSERT, DELETE` + `UPDATE (price, status, held_by_user_id, hold_expires_at, version)` (excludes `id, show_id, seat_id, screen_id`; includes `version` needed by `SECURITY INVOKER` `fn_release_expired_holds` and optimistic locking, plus `price` for admin pricing).
   - `coupons`: `SELECT, INSERT, DELETE` + `UPDATE (code, description, discount_type, discount_value, max_discount, min_order_amount, valid_from, valid_until, usage_limit, used_count, max_uses_per_user, is_active)` (excludes `id`; `created_at` and `created_by` do not exist in DDL; `code` is editable per Section 5.15 Admin Coupon Management).

2. **Open Question — Coupon Usage on `CONFIRMED -> CANCELLED`:**
   - The spec is silent on whether `coupons.used_count` / `coupon_usage` should be restored when a `CONFIRMED` booking is cancelled. Prompt #5 retains coupon usage (no restoration, matching Rule 11 requiring `coupon_usage` bookings to be `CONFIRMED` or `CANCELLED`) and flags this for user confirmation.

3. **Corrections C2, C3 & Trigger Ordering on `bookings`:**
   - C3: Extended `fn_protect_booking_financials` so `OLD.status <> 'HOLD' OR NEW.status <> 'HOLD'` freezes `ticket_subtotal`, `convenience_fee`, `discount_amount`, `total_price`, `coupon_id`, and identifiers.
   - Because `trg_bookings_enforce_lifecycle` runs alphabetically before `trg_bookings_protect_financials`, `trg_bookings_enforce_lifecycle` validates `payments.amount = OLD.total_price` on `HOLD -> CONFIRMED` so C2 same-update `total_price` tampering is always caught by `trg_bookings_protect_financials` (`Immutability violation`) rather than masked by the payment rule.

4. **Dev Seed Legal-Transition Rule:**
   - Recorded for Prompt #13 (`V100__dev_seed_data.sql` / seeders): all seed bookings/payments/seats/tickets must be inserted/transitioned through legal state-machine sequences (never inserting `CONFIRMED` bookings or `BOOKED` seats directly).

5. **Prompt #5 Runtime Execution Status:**
   - Docker remains unavailable on this host; `Section88IntegrityIT` and updated Prompt #3/#4 `*IT` suites are compiled and statically checked, while live PostgreSQL 16 Testcontainers executions remain **NOT EXECUTED**.

## Pre-Prompt #6 Remediation Decisions

1. **Table-Branched `fn_verify_seat_booking_coupling()` (`V1__baseline.sql`):**
   - Rewrote `fn_verify_seat_booking_coupling()` into explicit `TG_TABLE_NAME = 'show_seats'`, `'booking_seats'`, and `'bookings'` branches so PL/pgSQL never binds `NEW.id` on `booking_seats`/`show_seats` or `NEW.booking_id` on `bookings`/`show_seats`.
2. **Deferred-Commit State Lookup in `fn_verify_coupon_usage_booking()` (`V1__baseline.sql`):**
   - Updated `fn_verify_coupon_usage_booking()` to query current `public.bookings` and `public.coupon_usage` rows at `COMMIT` rather than inspecting intermediate `NEW` snapshots queued by earlier pre-confirmation updates in the 10-step payment transaction.
3. **Global Function Default ACL Revocation (`01-init-roles.sh` & `V1__baseline.sql`):**
   - Changed `ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator IN SCHEMA public REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;` to global `ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;` (without `IN SCHEMA public` or workaround owner `GRANT`) so PostgreSQL 16 writes `{cinepulse_migrator=X/cinepulse_migrator}` to `pg_default_acl` and denies `PUBLIC` `EXECUTE` on newly created functions.
4. **Maven Failsafe Lifecycle Activation (`backend/pom.xml`):**
   - Added `maven-failsafe-plugin` (`3.6.1`, `integration-test` + `verify`, `**/*IT.java`) to `<build><plugins>` so `.\mvnw.cmd -B clean verify` runs both `7` Surefire unit/smoke tests and `57` Failsafe PostgreSQL 16 integration tests (`-DskipITs` supported only when explicitly passed).
5. **SQLSTATE Cause-Chain Assertions (`SqlAssertions.java`) & `ReferenceDataIT` Isolation:**
   - Spring Framework 7.1 maps PostgreSQL `42501` to `BadSqlGrammarException` and commit-time deferred `P0001` exceptions to `TransactionSystemException`; permission and deferred-coupling tests now verify the exact underlying `SQLException.getSQLState()`.
   - `ReferenceDataIT` runs Flyway `V1`+`V2` against an isolated temporary DB inside the shared PostgreSQL 16 container so it is order-independent without spawning a second container (`1.915 GiB` Docker memory headroom).
6. **Global Lock Order Alignment (`FixtureBuilder` & `*IT` Tests):**
   - Updated `FixtureBuilder.settleBookingSuccess`, `TriggersAndLifecycleIT`, `Section88IntegrityIT`, and `HoldExpiryAndConcurrencyIT` to acquire `FOR UPDATE` locks in strict `bookings -> show_seats -> tickets -> payments -> refunds -> coupons` order prior to legal state transitions.
7. **Open Decisions & Non-Invention Boundaries Preserved:**
   - **INSERT-Time Hardening (`show_seats.status`, `coupons.used_count`):** Research Section 8.8 + Prompt #5 define `trg_show_seats_enforce_lifecycle` and `trg_coupons_protect_used_count` on `BEFORE UPDATE` only (`trg_show_seats_verify_coupling` already enforces deferred commit coupling on `show_seats` `INSERT`). Kept Section 8.8 scope unchanged without inventing extra triggers; flagged direct `INSERT INTO coupons (..., used_count > 0)` hardening as an open user decision.
   - **Coupon Usage on `CONFIRMED -> CANCELLED`:** Retained without restoration awaiting explicit user confirmation.
   - **Open Item `C13` (`fn_reconcile_next_whatsapp_webhook`):** No SQL DDL in `research/bms_dbms.txt`; deferred to Java `WhatsAppWebhookReconciler`.
   - **Compose Host Bind-Mount Check (`verify-infra`):** Initial isolated Compose attempt failed on directory sharing, so Docker Desktop file sharing was enabled by the user and verified end-to-end via an isolated `cinepulse_audit_final` Compose stack (`cinepulse-audit-final-postgres` on `15432` + `cinepulse-audit-final-redis` on `16379`), dot-sourced `dev-env.ps1`, `.\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=dev` (`V1` & `V2` `success=true`, `/actuator/health` HTTP `200` `UP`), live catalog privilege checks (`19/4/2/4/1`, `K1`, `0` `PUBLIC` function `EXECUTE`), and non-destructive `docker compose ... stop`.
   - **Prompt #6 Config Note (`application.yml` Redis Binding):** `application.yml` does not yet bind `spring.data.redis.host`/`port` to `${REDIS_HOST}`/`${REDIS_PORT}` (validated with process-level `SPRING_DATA_REDIS_HOST`/`PORT` overrides on audit port `16379`); Prompt #6 should map those properties cleanly.
   - **Host Environment:** **User** `JAVA_HOME` is now confirmed at `C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot` (`Machine` `JAVA_HOME` unset); parent Git root (`C:/Users/ankus`) tracks zero `CinePulse/` files (`?? CinePulse/`), so `git init` inside `C:\Users\ankus\CinePulse` is recommended upon user approval.

## Prompt #6 Decisions

1. **Dual-DataSource + Isolated Flyway Migrator Design:**
   - Primary `@Primary` `dataSource` (`cinepulse-app-pool`, max `20`, min `5`, connection timeout `5000ms`, `connectionInitSql = "SET statement_timeout = 5000; SET lock_timeout = 5000;"`) and `@Primary` `jdbcTemplate` authenticate strictly as `cinepulse_app`.
   - Secondary `roleManagerDataSource` (`cinepulse-role-manager-pool`, max `3`, min `1`, same 5s timeouts) and `roleManagerJdbcTemplate` authenticate as `cinepulse_role_manager` and are restricted by ArchUnit (`ArchitectureTest.roleManagerDataSourceOnlyAccessibleInUserPackage`) to `com.cinepulse.user..` and `com.cinepulse.config..`.
   - Flyway configures and runs via `spring.flyway.*` (`FLYWAY_USER` / `FLYWAY_PASSWORD`) without exposing a third `DataSource` bean in the Spring `ApplicationContext`. Both `DataSourceConfig` and `AuditService` are annotated `@Profile("!foundation-smoke")` so `foundation-smoke` and `@WebMvcTest` slices run cleanly without a live PostgreSQL instance.
2. **Global Exception Handler Ordering & RFC 9457 Overrides:**
   - `GlobalExceptionHandler` is annotated `@Order(Ordered.HIGHEST_PRECEDENCE)` so its `application/problem+json` responses (with `code`, `requestId`, `timestamp`, validation `errors`, `UnknownProperty` mapping, and `SQLState`/`P0001` trigger handling) run ahead of Spring Boot's default `ProblemDetailsExceptionHandler`.
3. **JSON Binding for `APP_TICKET_HMAC_KEYS`:**
   - Added `TicketHmacKeysConverter` (`@ConfigurationPropertiesBinding`) so JSON object strings (e.g., `{"1":"<32+ bytes>"}` matching `infra/.env.example` and Section 11.2) bind cleanly into `AppProperties.Security.ticketHmacKeys` (`Map<Integer, String>`).
4. **Rate Limiter Failure Policy (Prompt #6 Step 5 Decision):**
   - `RateLimiter.check(keyPrefix, id, maxPerMinute)` defaults to **fail-open (`failClosed = false`)** — if Redis is unreachable, the failure is logged as `WARN` and the request is allowed. An overload `check(..., failClosed = true)` throws `503 ServiceUnavailableException` when Redis is unreachable (available for high-sensitivity routes such as `/login` if configured in Prompt #7).
5. **Spec Section 4.11 `dateStripDays` Reconciliation:**
   - `research/bms_dbms.txt` Section 4.11 notes BookMyShow Android reference `10_theatre_showtimes` displays 6 days while CinePulse intentionally expands the DateStrip to **7 days** (`[Proposed CinePulse Design]`). Therefore `cinepulse.booking.date-strip-days` defaults to **`7`**.
6. **Module Dependency & Entity Mapping Decisions (30 Tables):**
   - All 30 V1 tables map 1:1 to JPA `@Entity` classes across domain packages (`common`, `user`, `catalog`, `coupon`, `show`, `review`, `booking`, `payment`, `refund`, `ticket`, `notification`) with an acyclic dependency DAG (`ArchitectureTest.topLevelModulesMustBeFreeOfCycles`). Immutable/non-updatable columns (`roles`, `users` identity/role/email/created_at, `tickets` identity/crypto columns, `show_seats` K1 locked IDs, append-only tables) are marked `updatable = false`.
7. **Carried-Over Open Questions & Dev Secrets Note:**
   - Retained open questions from Prompts #4/#5: (a) C13 `fn_reconcile_next_whatsapp_webhook` in Java `WhatsAppWebhookReconciler`; (b) retaining coupon usage on `CONFIRMED -> CANCELLED`; (c) `BEFORE INSERT` vs `BEFORE UPDATE` triggers on `show_seats`/`coupons`.
   - Resolved Pre-Prompt #6 `application.yml` Redis binding (`REDIS_HOST`, `REDIS_PORT`).
   - Note: `infra/scripts/dev-env.ps1` exports DB and Redis vars only; real `dev` boots now require 32+ byte `JWT_SECRET`, `REFRESH_TOKEN_PEPPER`, and `APP_TICKET_HMAC_KEYS` in environment variables per `FailFastModeValidator`.

## Prompt #7 Decisions

1. **Access-Token `authz_version` Cache (`auth:authz:{userId}`) & Immediate Invalidation:**
   - `JwtAuthenticationFilter` resolves current `(authzVersion, active, role)` via `AuthzCacheService` backed by Redis key `auth:authz:{userId}` (`"{authzVersion}:{isActive}:{role}"`, TTL = `authz-cache-seconds` = `60s`), falling back transparently to PostgreSQL `public.users JOIN public.roles` on cache miss or Redis outage.
   - `AdminRoleService.changeUserRole`, `UserService.updateUserStatus`, `UserService.changePassword`, `AuthService.resetPassword`, and `AuthService.logout(..., allSessions = true)` evict `auth:authz:{userId}` and increment `authz_version` / revoke all refresh tokens so active JWTs are rejected immediately (same-process synchronous eviction; an external SQL update waits at most the `60s` cache TTL unless evicted).
2. **Refresh Token Storage, Rotation & Replay Detection:**
   - Opaque 256-bit refresh tokens are salted/hashed with `SHA-256` (`SHA-256(pepper + ":" + rawToken)` for refresh rotation via `RefreshTokenService` — active tokens in `auth:refresh:{hash}`, per-user index in `auth:user_tokens:{userId}`, used tokens marked in `auth:refresh_used:{hash}`).
   - Atomic rotation uses Lua `CONSUME_REFRESH_FOR_ROTATION_LUA` (`RedisScripts.executeConsumeRefreshForRotation`): if a previously rotated hash is presented again (`REPLAY:<userId>`), all active refresh tokens in `auth:user_tokens:{userId}` are immediately revoked and HTTP `401` (`REFRESH_TOKEN_REUSE_DETECTED`) is returned.
   - Web routes (`/api/v1/users/login`, `/refresh`, `/logout`) transmit the refresh token solely in an `HttpOnly; SameSite=Lax; Path=/api/v1/users` cookie (`cinepulse_refresh`) guarded by `OriginGuardFilter` + double-submit `XSRF-TOKEN` / `X-XSRF-TOKEN` validation and never include `refreshToken` in JSON. Empty-body `POST /api/v1/users/logout` (including `application/x-www-form-urlencoded` or missing `Content-Type`) is accepted cleanly alongside optional JSON `{"allSessions": true}`.
   - Mobile routes (`/api/v1/mobile/auth/login`, `/refresh`, `/logout`) return the rotating `refreshToken` in JSON for Android Keystore encrypted storage and enforce `OriginGuardFilter` (`cinepulse.security.mobile-allowed-origins`).
3. **Password Policy Tightening vs. `research/bms_dbms.txt` Section 4.4:**
   - `research/bms_dbms.txt` Section `4.4` (line `183`) defines minimum length `>= 8` characters with strength hint (`8+ chars, uppercase, number`). Prompt #7's `ValidPasswordValidator` enforces **`8..72` UTF-8 bytes** (BCrypt 72-byte input bound so passwords are never silently truncated) plus at least **one letter (`Character::isLetter`) and one digit (`Character::isDigit`)**, hashed with `BCryptPasswordEncoder($2A, cost = 12)`.
4. **Password Reset Delivery Boundary (`devResetToken` Limitation):**
   - Because email/notification delivery providers are deferred to Prompt #11, `POST /api/v1/users/forgot-password` generates a single-use 256-bit token stored hashed in Redis (`auth:pwreset:{sha256}`, TTL = `password-reset-ttl-seconds` = `900s`), always returns a uniform HTTP `200` anti-enumeration message, and populates `devResetToken` **only** when the `dev` profile is active (`null` / omitted in non-`dev` profiles). Production password-reset email dispatch remains to be wired when notification delivery is implemented.
5. **WhatsApp Profile Consent Semantics (`PROFILE_SETTINGS`):**
   - `UserService.updateProfile` (`PUT /api/v1/users/me`) requires a valid E.164 `whatsappNumber` when `whatsappOptIn = true`, sets `whatsapp_opted_in_at = COALESCE(whatsapp_opted_in_at, NOW())` and `whatsapp_consent_source = 'PROFILE_SETTINGS'` (matching `research/bms_dbms.txt` line `446`), and masks the stored number in profile responses. Setting `whatsappOptIn = false` preserves historical `whatsapp_opted_in_at` / `whatsapp_consent_source` for consent auditability.
6. **Module Boundaries & Exception Mapping Updates:**
   - Added `AuthSettings`, `AuthenticatedUser`, `SessionInvalidationPort`, `ValidPassword`/`ValidPasswordValidator`, and `PageResponse` to `com.cinepulse.common` to keep the top-level module DAG strictly cycle-free (`ArchitectureTest.topLevelModulesMustBeFreeOfCycles`).
   - Added ArchUnit guard `ArchitectureTest.roleManagerDataSourceOnlyAccessibleInAdminRoleServiceAndConfig` restricting `roleManagerDataSource` / `roleManagerJdbcTemplate` strictly to `AdminRoleService` and `com.cinepulse.config..`.
   - Added `HttpMediaTypeNotSupportedException` (`415 UNSUPPORTED_MEDIA_TYPE`) and `HttpRequestMethodNotSupportedException` (`405 METHOD_NOT_ALLOWED`) handlers to `GlobalExceptionHandler` so client content-type/method mismatches emit RFC 9457 `ProblemDetail` rather than falling through to `500`.
   - Carried-over open questions from Prompts #4–#6 remain open for Prompts #8–#12 (`fn_reconcile_next_whatsapp_webhook` Java reconciler, coupon usage on cancellation, INSERT-time triggers on `show_seats`/`coupons`, SMTP/email dispatch for password reset).
7. **JWT Claim Names Verified Against Spec (`Prompt #7.1 Addendum`):**
   - Verified `research/bms_dbms.txt` Section `6` (line `520`), Section `7.1` (line `617`), Section `12.2` (line `2490`), and Section `15C` (line `2666`): the specification names the access-token authorization-version claim **`ver`** (`claims: sub, uid, role, ver=authzVersion`).
   - Verified `JwtService` already emits `"sub"` (`String.valueOf(userId)`), `"uid"`, `"role"`, **`"ver"`**, `"iat"`, `"exp"`, and `"jti"` and rejects tokens missing `"ver"`; corrected the Prompt #7 completion report text that had misstated `"authz_version"` instead of `"ver"`. See [part-07-open-decisions.md](file:///c:/Users/ankus/CinePulse/docs/progress/part-07-open-decisions.md) and [part-07-coverage.md](file:///c:/Users/ankus/CinePulse/docs/progress/part-07-coverage.md).

## Prompt #8 Decisions

1. **Movie Sort Options (`MovieSortOption`):**
   - Implemented exact spec Section 4.6 sort values with stable final `id ASC` tie-breaking:
     - `POPULARITY` (default): `votes_count DESC, rating DESC, id ASC`
     - `RATING_DESC`: `rating DESC, votes_count DESC, id ASC`
     - `RELEASE_DESC`: `release_date DESC, votes_count DESC, id ASC`
   - Invalid `sort` or `status` query parameters fail fast with `400 Bad Request` (`INVALID_SORT_OPTION` / `INVALID_STATUS_FILTER`).
2. **Derived Movie Status Values & Keyword-Search Default (`DerivedMovieStatus`):**
   - Value set: `NOW_SHOWING`, `COMING_SOON`, and `NO_UPCOMING_SHOWS` (spec Section 6 uses prose `"No upcoming shows in <City>"`; Prompt #8 establishes `NO_UPCOMING_SHOWS`).
   - Customer queries require `movies.is_active = TRUE`. Bookable shows require `shows.status = 'SCHEDULED' AND shows.start_at > NOW() AND theaters.is_active = TRUE`, scoped to `theaters.city_id` when given.
   - `COMING_SOON` checks `movies.release_date > (NOW() AT TIME ZONE COALESCE(cityTimezone, 'Asia/Kolkata'))::date` (with `cityTimezone` resolved from active theaters in `cityId`, falling back to `'Asia/Kolkata'`) AND zero bookable future shows in scope.
   - When `status` query parameter is omitted: defaults to `NOW_SHOWING` when `title` is empty, and `ALL` when `title` is non-blank so active released films with `NO_UPCOMING_SHOWS` still appear in keyword search per Section 6.
3. **Manual Fail-Open Catalog Caching & `SCAN` Eviction (`CatalogCacheService`):**
   - Uses `RedisGuard` (not Spring `@Cacheable`) so Redis outages log `WARN` and serve cleanly from PostgreSQL.
   - `cache:cities:all` (`TTL = 3600s`) caches unfiltered `GET /api/v1/cities` (`search` blank).
   - `cache:movies:city:{cityId}:p:{p}` (`TTL = 300s`) caches **only** default `GET /api/v1/movies/filter` calls (`cityId != null`, effective `status = NOW_SHOWING`, `size = 12`, default `sort = POPULARITY`, and no `genreId`/`languageId`/`formatId`/`title`/`minRating` filters).
   - All admin writes to cities, genres, languages, formats, movies, theaters, and screens trigger post-commit eviction deleting `cache:cities:all` and scanning/deleting `cache:movies:city:*` via Redis `SCAN` (never `KEYS`).
4. **Module DAG Preservation (`catalog` vs `show`) & N+1 Avoidance:**
   - Because `com.cinepulse.show.Show` depends on `com.cinepulse.catalog`, `com.cinepulse.catalog` queries `public.shows` via parameterized JPA `EntityManager` native queries (zero imports from `com.cinepulse.show`), keeping `ArchitectureTest.topLevelModulesMustBeFreeOfCycles` strictly green.
   - `MovieService` loads movie pages (`COUNT(*) OVER()`) and batch-fetches languages/formats/genres in at most 4–5 SQL statements total (`JOIN FETCH`), and `TheaterService` computes city theater aggregates (`screenCount`, `soundTypes[]`, `supportedFormats[]`) in 1 single native aggregate query + city-existence check.
5. **Spec Ambiguities & Prompt #8 Precedence Reconciliations:**
   - **`movie_cast` `photoUrl` vs. DDL:** `V1__baseline.sql` `movie_cast` defines `{id, movie_id, person_name, role_type, character_name, display_order}` with no `photo_url` column; DTOs expose the exact DDL fields per Prompt #8 Step 3 (`Cast item shape exactly per the movie_cast DDL`). Adding actor photos later would require a schema migration.
   - **Pagination Max Size (`movies/filter` vs. Other Paged Lists):** Per spec Section `4.6` line `213`, `GET /api/v1/movies/filter` enforces maximum `size <= 24` (`400 Bad Request` on `size > 24`), whereas all other paged admin lists (`cities`, `movies`, `theaters`, `screens`, `users`, `shows`) allow up to `size = 50`.
   - **`cities` Timezone Absence:** `cities` has no `timezone` column in V1; `cityTimezone` resolves from the first active theater in `cityId`, defaulting to `'Asia/Kolkata'`.
   - **Movie `minRating` Scale:** Validates `0..10` inclusive per Section 4.8.
   - **Carried-Over Open Questions Status:** (a) `fn_reconcile_next_whatsapp_webhook` Java reconciler (deferred until notification/webhook phase), (b) `coupon_usage` on `CONFIRMED -> CANCELLED` (resolved below in Prompt #5.1), (c) `BEFORE INSERT` hardening on `show_seats`/`coupons` (resolved below in Prompt #5.1), (d) production SMTP/email dispatch for password reset (deferred to environment/deployment config).

## Prompt #5.1 Decisions (Addendum — INSERT-Time Integrity & Frozen Seat Price)

1. **Gap 1 — INSERT-Time Trigger Hardening (`V1__baseline.sql`):**
   - `show_seats` (`trg_show_seats_enforce_lifecycle` / `fn_enforce_show_seat_lifecycle` changed to `BEFORE INSERT OR UPDATE`): every inserted `show_seats` row MUST start with `status = 'AVAILABLE'`, `held_by_user_id IS NULL`, and `hold_expires_at IS NULL` (enforced ahead of `CHECK` and deferred coupling constraints for both `migrator` and `cinepulse_app`).
   - `coupons` (`trg_coupons_protect_used_count` / `fn_protect_coupon_used_count` changed to `BEFORE INSERT OR UPDATE`): every inserted `coupons` row MUST start with `used_count = 0`; `+1`-only increment and `<= usage_limit` guards remain enforced on `UPDATE`.
2. **Gap 2 — Frozen `show_seats.price` After Creation (`V1__baseline.sql`):**
   - Verified in `research/bms_dbms.txt` (Sections 5, 6, 7, 9.3) that no operation modifies `show_seats.price` after show creation (`tierPriceSummary` reads the frozen price).
   - Removed `price` from `GRANT UPDATE (...) ON show_seats TO cinepulse_app`, leaving `GRANT UPDATE (status, held_by_user_id, hold_expires_at, version) ON show_seats TO cinepulse_app`, and rejected `NEW.price IS DISTINCT FROM OLD.price` in `fn_enforce_show_seat_lifecycle()`.
3. **Final Function & Trigger Inventory:**
   - Unchanged at **16 functions** and **17 triggers** in `public` (verified by `FunctionInventoryAndAclIT`).
4. **Owner Decision — Coupon Usage on `CONFIRMED -> CANCELLED`:**
   - **Decision:** Coupon usage is **not restored** when a `CONFIRMED` booking is cancelled. Consumed `coupon_usage` rows and `coupons.used_count` remain permanently incremented.
5. **Local Docker Compose Volume Note:**
   - Because `V1__baseline.sql` changed, an existing local persistent PostgreSQL volume (`cinepulse_cinepulse_pgdata` used by `cinepulse-postgres`) retains pre-5.1 triggers/grants and the prior Flyway checksum; run `docker compose -f infra/docker-compose.yml down -v` before bringing up the Compose stack cleanly.

## Prompt #9 & Audit Remediation Decisions

1. **Seat Price Calculation (`PricingService.calculateSeatPrice`):**
   - Formula: `basePrice.multiply(seatCategory.defaultMultiplier).setScale(2, RoundingMode.HALF_UP)`.
   - Validates positive `basePrice` and `defaultMultiplier` with at most 2 decimal places (`BigDecimal`, never floating point).
   - Stored as frozen snapshots in `show_seats.price` on `POST /api/v1/admin/shows` strictly for `seats.is_active = TRUE`; subsequent updates to `seat_categories.default_multiplier` or seat deactivation do not mutate existing `show_seats.price`, `tierPriceSummary[]`, or `SeatLayoutDto`.
2. **`statusColor` Availability Thresholds (`cinepulse.show.filling-fast-percent`, default `25`):**
   - Configured via `cinepulse.show.filling-fast-percent` (`AppProperties.Show`, default `25`, env `SHOW_FILLING_FAST_PERCENT`) matching spec Section `4.11` with exact integer cross-multiplication (avoiding floating-point rounding drift):
     - `SOLD_OUT`: `availableSeats == 0` (or `totalSeats == 0`)
     - `GREEN`: `availableSeats * 100 >= totalSeats * fillingFastPercent` (`>= 25%` by default)
     - `AMBER`: `0 < availableSeats * 100 < totalSeats * fillingFastPercent` (`> 0%` and `< 25%` by default)
   - Counts expired `HOLD` rows (`hold_expires_at <= NOW()`) as available per Section `9.3`.
3. **Cancelled & Past Show Seat Layouts (`GET /api/v1/shows/{showId}/seat-layout`):**
   - `status == CANCELLED` -> `410 Gone` (`SHOW_CANCELLED`).
   - `status == COMPLETED` or `start_at <= dbNow` -> `410 Gone` (`SHOW_ALREADY_STARTED`).
4. **`bufferMinutes` & `startAt` Rules (`POST /api/v1/admin/shows`):**
   - `bufferMinutes` defaults to `20` when omitted, constrained to `0 <= bufferMinutes <= 180` (never silently clamped).
   - `startAt` accepts ISO-8601 date-time with offset (used directly as UTC instant) or without offset (resolved in `theater.timezone`; nonexistent DST gap times and ambiguous DST fall-back times rejected `400 Bad Request`).
   - Exclusion constraint `SQLSTATE 23P01` (`excl_shows_screen_no_overlap`) maps in `GlobalExceptionHandler` to `409 Conflict` with code **`SHOW_OVERLAP`**.
5. **Show Cancellation Deferral:**
   - `PUT /api/v1/admin/shows/{id}/cancel` and `PUT /api/v1/admin/shows/{id}` remain deferred until `RefundService` is implemented in a later prompt.
6. **Flaky-Test Hardening & Post-Commit Eviction (`JwtInvalidationAndAdminUsersIT` + `AuthService`):**
   - Hardened `JwtInvalidationAndAdminUsersIT` reciprocal concurrent admin demotion test (`#105`): preserved strict `JwtAuthenticationFilter` `401` invalidation on bumped `authz_version`, updated the HTTP race assertion to accept `one 200` and `one 401 or 409` plus verifying 1 active `ADMIN` and 1 `USER` remain in DB, and added a deterministic parallel `AdminRoleService#105` test proving `1 OK + 1 ADMIN_ROLE_CONFLICT (409)` — proven `20/20` consecutive passes.
   - Updated `AuthService.logout(..., allSessions = true)` and `AuthService.resetPassword(...)` to evict `auth:authz:{userId}` and revoke refresh tokens via `TransactionSynchronization.afterCommit()` (closing a pre-commit stale-read window).

## Prompt #10 Decisions

1. **Expired-but-Unswept `HOLD` Cancellation (`PUT /api/v1/bookings/{id}/cancel-hold`):**
   - Allows the owning user (`booking.user_id == authUid`) to cancel a `HOLD` booking even if `hold_expires_at <= NOW()`, provided `HoldExpiryScheduler` (`fn_release_expired_holds`) has not yet transitioned it to `EXPIRED`.
   - Follows strict global lock order (`bookings FOR UPDATE` -> `show_seats` `(show_id, seat_id) ASC FOR UPDATE`), transitions `HOLD -> CANCELLED`, sets `cancelled_at = dbNow`, releases only held `show_seats` owned by that user/booking back to `AVAILABLE`, appends `booking_status_history` (`HOLD -> CANCELLED`), and executes ownership-verified Lua compare-DEL post-commit.
   - If `HoldExpiryScheduler` already committed `EXPIRED`, `cancel-hold` returns `409 Conflict` (`BOOKING_NOT_IN_HOLD`).

2. **Booking Reference Format (`BookingService.generateBookingReference`):**
   - Uses `"CP-" + YYYYMMDD + "-" + 6 uppercase Crockford-alphabet characters` (`SecureRandom`, UTC date, `18` characters within `VARCHAR(24)`), matching spec Section `4.17` examples.

3. **Booking Hold & Sweeper Configuration Properties (`AppProperties.Booking`):**
   - Added `holdRateLimitPerMinute` (default `20`), `holdSweepFixedDelayMs` (default `30000`, `@Min(50)`), `holdSweepBatchSize` (default `100`), `holdSweepEnabled` (default `true`), and `dbPoolShedThreshold` (default `0.85`), bound in `application.yml` with environment overrides (`HOLD_RATE_LIMIT_PER_MINUTE`, `HOLD_SWEEP_FIXED_DELAY_MS`, `HOLD_SWEEP_BATCH_SIZE`, `HOLD_SWEEP_ENABLED`, `DB_POOL_SHED_THRESHOLD`) and a backward-compatible 6-argument constructor overload.
   - Added `@Configuration @EnableScheduling` (`SchedulingConfig` in `com.cinepulse.config`, gated on `!foundation-smoke` and `cinepulse.booking.hold-sweep-enabled=true`).

4. **Audit Trail & Degraded-Mode Pool Shedding:**
   - All hold transitions (`NULL -> HOLD`, `HOLD -> EXPIRED`, `HOLD -> CANCELLED`) record immutable rows in `booking_status_history` (`booking_id, old_status, new_status, reason, changed_at` — note V1 `booking_status_history` does not include a `changed_by_user_id` column). `audit_logs` remains scoped to admin actions and notification/payment/webhook audit records.
   - When the `redisSeatLock` circuit breaker is `OPEN` (or trips during `acquireAll`), `RedisSeatLockService` checks primary `HikariPoolMXBean` utilization (`activeConnections / maximumPoolSize >= dbPoolShedThreshold`); `BookingService.createHold` runs this proactive check before PostgreSQL reads when already `OPEN` so degraded-mode saturation sheds immediately with `503 SERVICE_UNAVAILABLE` without blocking on JDBC acquisition timeouts.

5. **ORM Frozen-Price Alignment (`ShowSeat.price`):**
   - Marked `ShowSeat.price` with `updatable = false` so Hibernate dirty-checking aligns with Prompt #5.1 Gap 2 (`cinepulse_app` column-restricted `GRANT UPDATE (status, held_by_user_id, hold_expires_at, version) ON show_seats`).
