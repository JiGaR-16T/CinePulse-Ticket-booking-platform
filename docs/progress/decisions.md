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

## Prompt #11 Decisions

1. **Coupon Discount Base & Zero-Amount Bookings:**
   - Convenience fee is always computed from pre-discount `ticket_subtotal` (`LEAST(ROUND(ticket_subtotal * 0.10, 2, HALF_UP), convenience_fee_max_inr)`).
   - `min_order_amount` is validated against `ticket_subtotal` per spec Section `4.15`.
   - Computed discount applies against payable total (`ticket_subtotal + convenience_fee`), capped at `max_discount` (if present) and `payableBeforeDiscount` (`ticket_subtotal + convenience_fee`), yielding `total_price = GREATEST(0.00, ticket_subtotal + convenience_fee - discount_amount)` matching `chk_bk_total_math` and allowing `100%` `PERCENTAGE` and full `FLAT` coupons to settle zero-amount (`₹0.00`) bookings per spec Section `4.15`, Test `#71`, and Prompt #11 Step 4.
   - Module DAG preservation: `CouponService` reads `public.bookings` via `JdbcTemplate` (`com.cinepulse.coupon` never imports `com.cinepulse.booking`), keeping `ArchitectureTest.topLevelModulesMustBeFreeOfCycles` green.

2. **`MockPaymentProvider` `transactionRef` Format:**
   - Spec Section `4.16` explicitly specifies `SIM-TXN-...` (`transaction_ref VARCHAR(64) NOT NULL UNIQUE`).
   - Implemented as `"SIM-TXN-" + 12 uppercase CSPRNG Crockford Base32 characters` (`20` chars total), matching Section `4.16` while preserving CSPRNG Crockford uniqueness from Prompt #11 `DECISIONS SO FAR`.

3. **Notification Outbox Columns, Package Visibility & Template Rendering:**
   - Public port `BookingNotificationOutbox` in `com.cinepulse.notification` is implemented by package-private `@Service NotificationOutboxWriter`, rendering templates solely from DB entities (`bookings`, `booking_seats`, `shows`, `movies`, `theaters`, `users`).
   - `IN_APP` outbox row uses `channel = 'IN_APP'`, `delivery_mode = 'MOCK'`, `status = 'DELIVERED'`, `delivered_at = dbNow`, `idempotency_key = "BOOKING_CONFIRMED:<bookingId>:IN_APP"`.
   - `WHATSAPP` outbox row uses `channel = 'WHATSAPP'`, `delivery_mode = activeWhatsappMode` (`MOCK` or `TEST`), `template_name = cinepulse.whatsapp.template-name`, `destination_masked = UserService.maskWhatsappNumber(...)`, `idempotency_key = "BOOKING_CONFIRMED:<bookingId>:WHATSAPP"`, `status = 'MOCK_GENERATED'` in `MOCK` mode (appending `"Demo WhatsApp Preview — Not Externally Delivered"` below the verbatim Section `9.5.3` template) or `'QUEUED'` in `TEST` mode, and zero `notification_delivery_attempts` rows in `MOCK`.

4. **Expired-Hold Settlement Persistence (`Edge 8`):**
   - `PaymentService.simulate` executes writes inside `TransactionTemplate` (`ISOLATION_READ_COMMITTED`) returning a sealed `TxOutcome` (`Replay`, `HoldExpired`, `Completed`).
   - When an active-looking `HOLD` has `hold_expires_at <= dbNow` or inconsistent seat ownership, the transaction transitions `HOLD -> EXPIRED`, releases only caller-owned `HOLD` seats to `AVAILABLE`, appends `booking_status_history`, and **commits cleanly** (`TxOutcome.HoldExpired`); post-commit, `PaymentService` performs Lua compare-and-delete on Redis keys and throws `409 ConflictException("HOLD_EXPIRED", ...)` outside the committed transaction.

5. **Covered Research Test IDs (Prompt #11):**
   - Core matrix & lifecycle cases from `#1–#56`: `#1`–`#3` (`PENDING`-only insert, `PENDING -> terminal`, terminal immutability), `#7` (`ACTIVE`-only ticket insert), `#12`–`#14` (append-only snapshots/history/non-deletion), `#22`–`#23` (`MOCK` mode zero HTTP & zero `notification_delivery_attempts`), `#25` (convenience fee boundary & `₹0.00` total), `#31`–`#34` (exact 10-step order, premature ticket `INSERT` rejected, failure-injection rollback across steps 3–9, retained `bookings.hold_expires_at` & cleared `show_seats` hold fields).
   - Section `13.3` architecture-stage integrity cases: `#110`–`#112` (booking transition matrix, `CONFIRMED` requires `SUCCESS` payment, same-`UPDATE` financial protection) and `#115`–`#116` (concurrent global `usage_limit` & `max_uses_per_user` races, `coupons.used_count == COUNT(coupon_usage)` parity, `FAILED`/`CANCELLED`/`TIMED_OUT` non-consumption).
   - Carried-over open items for later prompts: `C13` Java `WhatsAppWebhookReconciler` & outbox worker (`TEST` dispatch), confirmed-booking cancellation & `RefundService` (`MockRefundProvider` / Test `#71`), ticket retrieval/validation endpoints, show cancellation, and production SMTP email dispatch.

---

## Prompt #11.1 Addendum Decisions (2026-12-06)

1. **Portable `byte-buddy-agent` JVM Argument in `backend/pom.xml`:**
   - Replaced manual `-DargLine=-javaagent:<absolute-path>` overrides with `maven-dependency-plugin` (`properties` goal bound to `initialize`) resolving `${net.bytebuddy:byte-buddy-agent:jar}` directly from the active Maven local repository on any OS/machine, passed via `<argLine>-javaagent:${net.bytebuddy:byte-buddy-agent:jar}</argLine>` in both `maven-surefire-plugin` and `maven-failsafe-plugin`.
   - Verified plain `mvnw.cmd -B clean verify` / `./mvnw -B clean verify` executes both Surefire and Failsafe suites cleanly with zero `-DargLine` or custom test flags.
2. **Environment Note (Windows Sandbox & Docker Desktop Named Pipe):**
   - No Docker or Windows host-specific settings exist inside `pom.xml`. Running Testcontainers integration tests on Windows requires standard host access to `\\.\pipe\docker_engine` (Docker Desktop running) and JDK 21 on `JAVA_HOME`.
3. **Complete Payment/Coupon/QR/Outbox Coverage Proof (`docs/progress/part-11-coverage.md`):**
   - Mapped all 17 Prompt #11.1 items (`COVERED`, zero `MISSING` rows) and strengthened tests covering secret non-leakage in `QrTokenServiceTest`, exact rendered Section 9.5.3 notification message comparison (`MOCK` and `TEST`), premature `ACTIVE` ticket rejection with an existing `PENDING` payment, rollback `booking_status_history` count, expired `HOLD` preview (`409 HOLD_EXPIRED`), `HALF_UP` rounding (`32.175 -> 32.18`), `FLAT > payableTotal` clamping, exhausted coupon omission from `GET /api/v1/offers`, `CANCELLED`/`TIMED_OUT` coupon non-consumption, coupon switching `A -> B -> none`, admin `HOLD`-reference delete protection (`409 COUPON_IN_USE`), client-tampered payment amount immunity, and zero `payments` rows for losing concurrent coupon race holds.

---

## Prompt #12 Decisions (2026-12-06)

1. **Admin Show Cancellation Atomicity & Isolation (`PUT /api/v1/admin/shows/{id}/cancel`):**
   - Implemented as a two-phase process in `ShowCancellationService` + `ShowService.cancelShowHeaderAndEvictCache` + `PerBookingShowCancellationExecutor`:
     1. Phase 1 commits `shows.status = 'CANCELLED'` (preventing new seat holds via `409 SHOW_CANCELLED`), records `ADMIN_SHOW_CANCEL` in `audit_logs`, and evicts catalog Redis caches (`CatalogCacheService.evictCatalogCachesAfterCommit()`) inside its own transaction.
     2. Phase 2 queries affected `HOLD` and `CONFIRMED` bookings on that show ascending by `bookings.id` and settles each booking inside its own `PROPAGATION_REQUIRES_NEW` (`ISOLATION_READ_COMMITTED`) transaction under Section 9.2 global lock order (`bookings -> show_seats -> tickets -> payments -> refunds`). `USED` tickets are left untouched and counted under `skippedUsedTickets`; `HOLD` bookings release held seats & clean Redis locks post-commit; individual booking failures roll back only that booking and populate `failures[]` so the endpoint stays safely idempotent and re-runnable.
2. **Coupon Usage Retention on Booking Cancellation:**
   - Verified against spec (`Section 10 Flow 2`, `Section 13 Test #70`) and `V1__baseline.sql` `fn_verify_coupon_usage_booking` (`bookings.status` with `coupon_usage` must remain in `('CONFIRMED', 'CANCELLED')`): applied coupons remain consumed (`coupons.used_count` and `coupon_usage` are NOT restored or deleted upon booking cancellation). Refunds reimburse only the net collected `payments.amount` (or skip refund creation cleanly with `NOT_APPLICABLE_ZERO_AMOUNT` when `payments.amount = 0.00`).
3. **In-App Cancellation Notification Outbox (`BOOKING_CANCELLED:<bookingId>:IN_APP`):**
   - `V1__baseline.sql` (`notifications.event_type` allows `'BOOKING_CANCELLED'`, `channel` allows `'IN_APP'`, `delivery_mode` `'MOCK'`, `status` `'DELIVERED'`) and spec Section 10 Flow 2 + Section 7.3 explicitly support cancellation notifications. Implemented `BookingNotificationOutbox.writeBookingCancelledInAppOutbox` inserting an idempotent `IN_APP` notification (`idempotency_key = "BOOKING_CANCELLED:<bookingId>:IN_APP"`, `ON CONFLICT (idempotency_key) DO NOTHING`) inside the `CONFIRMED -> CANCELLED` cancellation transaction with zero external WhatsApp dispatch.
4. **Module DAG Ports (`BookingPostPaymentPort` & `ShowCancellationPort`) and Non-Locking `FOR UPDATE` Boundaries:**
   - Kept `com.cinepulse.*` acyclic (`ArchitectureTest.topLevelModulesMustBeFreeOfCycles`): `BookingController` (`com.cinepulse.booking`) delegates view/cancel calls via `BookingPostPaymentPort` to `BookingLifecycleService` (`com.cinepulse.admin`), and `AdminShowController` (`com.cinepulse.show`) delegates show cancellation via `ShowCancellationPort` to `ShowCancellationService` (`com.cinepulse.admin`).
   - Excluded catalog tables (`movies`, `screens`, `theaters`) and `bookings` (from `RefundService.retryRefund`, which locks `payments -> refunds` only) from `@Lock(LockModeType.PESSIMISTIC_WRITE)` joins so lock order never inverts or serializes unrelated operations on catalog entities.
5. **Covered Research Test IDs (Prompt #12):**
   - Core lifecycle & immutability cases from `#1–#56`: `#4` (`INITIATED`-only refund `INSERT`), `#5` (`INITIATED -> PROCESSED | FAILED` and `FAILED -> PROCESSED`), `#6` (`PROCESSED` refund immutability & zero-amount rule), `#7–#11` (`ACTIVE` ticket creation, `ACTIVE -> USED | VOIDED`, terminal ticket immutability, no core field updates or deletes), `#12–#14` (append-only `booking_seats`/`booking_status_history`/`audit_logs`, non-deletion), `#70` (coupon usage kept intact on `CANCELLED` booking).
   - Security / parity ID `#71`: Zero-amount (`₹0.00`) cancellation parity across customer `PUT /api/v1/bookings/{id}/cancel`, `PUT /api/v1/admin/bookings/{id}/cancel`, and `PUT /api/v1/admin/shows/{id}/cancel` (`NOT_APPLICABLE_ZERO_AMOUNT`, zero `refunds` rows).
   - Carried-over open items for later prompts: notification read APIs (`GET /api/v1/notifications/me`, `PATCH .../read`), `C13` `TEST`-mode WhatsApp outbox dispatch + lease recovery + `WhatsAppWebhookReconciler`, reviews, reports, admin dashboard stats, and admin audit/payment read views.

---

## Prompt #13 Decisions (2026-12-06)

1. **HTTP `5xx` Retry Mapping Precedence (`OutboxWorker` / `MetaWhatsAppClient`):**
   - Research spec Section `9.5.2` categorized `HTTP 5xx` alongside `DELIVERY_UNKNOWN`, whereas Prompt #13 explicitly directs `HTTP 429/5xx or connect failure -> FAILED with is_auto_retry_safe = TRUE` with exponential backoff (`1m, 5m, 15m`) capped at `retry_count < 3` (then `FAILED, is_auto_retry_safe = FALSE`), while `4xx -> FAILED` (`is_auto_retry_safe = FALSE`) and read-timeout-after-send / missing `wamid` -> `DELIVERY_UNKNOWN` (`is_auto_retry_safe = FALSE`). Prompt #13's explicit rule is implemented.
2. **Automatic Retry Metric Separation (`retry_count` vs `last_reserved_attempt_seq` vs `attempt_number`):**
   - Initial `QUEUED -> SENDING` dispatch is attempt #1 (`retry_count = 0`); if it suffers a retryable failure (`429`/`5xx`/`CONNECT_FAILED`), `retry_count` remains `0` with `next_retry_at = +1m`. Each automatic retry (`prior_status == FAILED`) increments `retry_count` (`1 -> +5m`, `2 -> +15m`, `3 -> is_auto_retry_safe = FALSE, next_retry_at = NULL`), cleanly separating automatic retries (`max 3`) from total outbound attempt reservations (`last_reserved_attempt_seq`, `1..4`) and recorded attempt results (`COUNT(notification_delivery_attempts)`).
3. **Stale Worker & `WebhookReconciliationTrigger` Boundary:**
   - When fenced completion (`WHERE id = ? AND status = 'SENDING' AND lease_token = ? AND locked_until >= NOW()`) updates `0` rows, `OutboxWorker` does NOT overwrite `notifications` and does NOT insert a new `notification_delivery_attempts` row (keeping existing attempts intact per spec Section `6.9` and `9.2`), instead appending `NOTIFICATION_STALE_WORKER_IGNORED` in `audit_logs` (with `provider_message_id` and `biz_opaque_ref`, never logging raw `lease_token`) and calling `WebhookReconciliationTrigger.reconcileAfterWamid(...)`. `NoOpWebhookReconciliationTrigger` serves as the temporary placeholder bean until Prompt #14 installs `WhatsAppWebhookReconciler`.
4. **Configurable Graph Base URL & Test Worker Isolation:**
   - Added `cinepulse.whatsapp.graph-base-url` (default `https://graph.facebook.com`), `write-timeout-ms` (`10000`), `worker-enabled` (`true`), `worker-fixed-delay-ms` (`5000`), `worker-batch-size` (`10`), `lease-recovery-enabled` (`true`), `lease-recovery-fixed-delay-ms` (`30000`), and `retry-backoff-minutes` (`[1, 5, 15]`) on `AppProperties.Whatsapp` (preserving a backwards-compatible 13-arg constructor). `PaymentWhatsappTestModeOutboxIT` disables background workers to keep its immediate post-payment `QUEUED` assertion deterministic, while `WhatsAppEventDrivenWorkerIT` tests `@TransactionalEventListener(AFTER_COMMIT)` automatic dispatch against WireMock.
5. **Covered Research Cases & Open Items Carried Forward:**
   - Covered `#22–#23` (`MOCK` offline & zero `notification_delivery_attempts`), `#19–#20` (monotonic pre-HTTP `last_reserved_attempt_seq` & post-crash continuity), and `#79` worker side (late `wamid` recorded via `NOTIFICATION_STALE_WORKER_IGNORED` without overwriting `DELIVERY_UNKNOWN`).
   - Carried-over open items for Prompt #14+: `WHATSAPP` webhook receiver (`GET`/`POST /api/v1/webhooks/whatsapp`), `C13` `WhatsAppWebhookReconciler` (`#72–#82` webhook cases + `#15–#18`), and Admin notification monitor + manual retry (`#21`, `/api/v1/admin/notifications/**`).

---

## Prompt #14 Decisions (2026-12-06)

1. **Confirmed Absence of `fn_reconcile_next_whatsapp_webhook` & Java `WhatsAppWebhookReconciler`:**
   - Verified `V1__baseline.sql` contains zero occurrences of `fn_reconcile` / `reconcile`. Implemented the sequential one-event-at-a-time reconciler cleanly in Java (`WhatsAppWebhookReconciler` replacing Prompt #13's `NoOpWebhookReconciliationTrigger`), executing each reconciliation iteration in its own `ISOLATION_READ_COMMITTED` transaction:
     1. Locks `public.notifications` row `FOR UPDATE` (`LOCK_NOTIFICATION_SQL`) so concurrent reconcilers for the same notification serialize cleanly without requiring `UPDATE` row-locks (`FOR UPDATE`) on Group D append-only `public.audit_logs`.
     2. Selects strictly ONE unapplied `WHATSAPP_WEBHOOK_EVENT` matching `provider_message_id` (`wamid`) OR early-race `biz_opaque_ref` (`CP_NOTIF:<id>:<seq>`) when `notifications.provider_message_id IS NULL`, ordered deterministically by `ORDER BY COALESCE(ev.provider_event_at, ev.created_at) ASC, ev.id ASC LIMIT 1` where `NOT EXISTS` a matching `WA_RECONCILED:<event_dedup_key>` marker.
     3. Evaluates the exact 9-state forward-only transition table (`QUEUED`, `SENDING`, `ACCEPTED_BY_PROVIDER`, `SENT`, `DELIVERED`, `READ`, `FAILED`, `DELIVERY_UNKNOWN`, `SKIPPED_NO_CONSENT`, plus ignoring `MOCK_GENERATED`/`PENDING`/`UNAVAILABLE`), never touching `bookings` or `payments` and never downgrading `DELIVERED` or `READ`.
     4. Marks strictly that single event with `event_dedup_key = 'WA_RECONCILED:' || ev.event_dedup_key` as `WHATSAPP_WEBHOOK_APPLIED` or `WHATSAPP_WEBHOOK_IGNORED`; any failure during `UPDATE notifications` rolls back both the status update and the audit marker cleanly.
2. **Deterministic PII-Free `event_dedup_key` Construction (`WhatsAppWebhookService`):**
   - Because raw Meta `wamid` values plus timestamps can exceed `audit_logs.event_dedup_key VARCHAR(128)` and raw `recipient_id` contains phone PII, `event_dedup_key` is constructed deterministically as `"WA_EVT:" + sha256Hex(providerMessageId + "|" + normalizedStatus + "|" + rawTimestamp + "|" + recipientId + "|" + errorCode + "|" + bizOpaqueRef)` (`71` chars total, resulting in `85`-char `"WA_RECONCILED:" + eventDedupKey` markers strictly within `VARCHAR(128)` and zero raw phone leakage).
3. **Webhook Transport Hardening & `MOCK` Mode Isolation (`WebhookRawBodyFilter`, `CorsConfig`, `WhatsAppWebhookController`):**
   - `WebhookRawBodyFilter` buffers incoming `/api/v1/webhooks/**` `POST` bytes once up to `cinepulse.whatsapp.webhook-max-body-bytes` (default `262144` bytes; returning RFC 9457 `413` above limit) before any downstream JSON parsing.
   - `WhatsAppWebhookController` enforces fail-open per-IP rate limiting via `RateLimiter` (`wa_webhook`), rejects `MOCK` mode with `404` on both `GET` and `POST`, verifies `hub.verify_token` (`GET`) and `X-Hub-Signature-256` `"sha256="` HMAC-SHA256 over raw bytes (`POST`) with constant-time `MessageDigest.isEqual` before parsing JSON, persists `WHATSAPP_WEBHOOK_EVENT` rows synchronously BEFORE returning `200`, and maps any DB persistence error to `500` (`WebhookPersistenceException`) so Meta retries. `CorsConfig` registers an empty `CorsConfiguration` on `/api/v1/webhooks/**` so cross-origin browser requests are blocked.
4. **Admin Monitor & Manual Retry (`AdminNotificationController` / `AdminNotificationService`):**
   - Exposes `GET /api/v1/admin/notifications` (set-based batch queries with zero N+1 returning active server config, global unmatched webhook count, and all 5 distinct metrics without `lease_token` or secrets) and `POST /api/v1/admin/notifications/{id}/retry` (runs reconciler first, blocks `MOCK`/`IN_APP` with `400`, requires non-blank `reason` and `confirmDuplicateRisk=true` for `DELIVERY_UNKNOWN`, blocks non-retryable or newly reconciled states with `409`, writes `NOTIFICATION_ADMIN_RETRY`, increments `last_reserved_attempt_seq` under fresh `lease_token`, and preserves automatic `retry_count`).
5. **Covered Research Test IDs (Prompt #14):**
   - WhatsApp Reconciliation & Notification Audit Cases `#72–#82`: `#72` (early `SENT`/`DELIVERED`/`READ` before `wamid` save), `#73` (out-of-order timestamp replay), `#74` (strict single-event marking per step), `#75` (idempotent duplicate webhook persistence/reconciliation), `#76–#77` (no `DELIVERED`/`READ` downgrades by late `SENT` or contradictory `FAILED`), `#78` (10 concurrent webhooks + 10 reconcilers), `#79` (stale worker late `wamid` recovery via `NOTIFICATION_STALE_WORKER_IGNORED`), `#80` (atomic rollback on `UPDATE notifications` failure), `#81` (unmatched unknown `wamid` & unrecognized status `"PAUSED"`), `#82` (equal-timestamp `id ASC` tie-breaker). Plus `#15–#18`, `#21`, `#22–#23` and `AuthorizationMatrixIT` confirming `/api/v1/webhooks/whatsapp` is the sole non-auth public write path.
   - Carried-over open items for later prompts: Dev Seed (`V100` / `DemoTicketBootstrapRunner`), Frontend React + Capacitor 8 UI (`Prompts #16+`).

---

## Prompt #15 Decisions (2026-12-06)

1. **Movie Reviews Eligibility & Trigger-Exclusive Rating Maintenance (`Section 4.9`, `trg_reviews_sync`):**
   - Verified spec Section `4.9` imposes **no** prior-booking requirement before posting a review; authenticated customers may submit `1..10` integer ratings + optional `<= 1000`-char comments (`POST /api/v1/movies/{id}/reviews`), restricted to one review per `(user_id, movie_id)` (`409` on duplicate).
   - `ReviewService` and `Movie` contain zero SQL/JPQL writes or setters for `movies.rating` / `movies.votes_count` (enforced by `ReviewValidationAndNoRatingWriteUnitTest`); PostgreSQL trigger `trg_reviews_sync` (`fn_sync_movie_rating()`) recalculates both columns atomically, while `ReviewService` evicts catalog caches post-commit via `CatalogCacheService.evictCatalogCachesAfterCommit()`.
   - Public `GET /api/v1/movies/{id}/reviews` clamps `size <= 50`, omits reviewer emails cleanly, and computes `mine` solely when an authenticated principal matches `reviews.user_id`.

2. **Date Windows, Theater Timezone Bucketing & CSV Formula Neutralization (`ReportService`, `CsvExportWriter`):**
   - When `from` / `to` are omitted, `ReportService` defaults to the trailing 30-day window ending today in `Asia/Kolkata` (or the first active theater's timezone when `cityId` is provided), rejecting `from > to` or inclusive windows `> 366` days with `400`.
   - Daily trends and movie/show revenue CTEs isolate `payments`, `refunds`, and `booking_seats` per `booking_id` prior to aggregation (eliminating Section `8.6` multi-seat fan-out multiplication) and bind timezones inside a derived subquery (`zoned_bookings.trend_day`) to satisfy PostgreSQL strict `GROUP BY` parameter equivalence.
   - `CsvExportWriter` emits BOM-free UTF-8 RFC 4180 CSV with dot-separated `BigDecimal` formatting (`0.00`), prefixes cells beginning with `=`, `+`, `-`, `@` with a single `'` to block spreadsheet formula injection, and returns `Content-Disposition: attachment` filenames carrying the report type and date range.

3. **Read-Only Audit Log Redaction & Simulated Payments Ledger (`AuditLogQueryService`, `AdminPaymentService`):**
   - `GET /api/v1/admin/audit-logs` recursively strips JSON keys matching `token`, `secret`, `password`, `lease`, or `authorization` and redacts `Bearer ...` tokens and raw E.164 phone numbers even on malformed fallback text.
   - `GET /api/v1/admin/payments` returns read-only simulated `MOCK` / `MOCK_GATEWAY` records (setting `paidAt = null` unless `paymentStatus == SUCCESS`).

4. **Spec Section 7 Backend API Surface Verification (`SpecSection7EndpointCoverageIT`):**
   - `SpecSection7EndpointCoverageIT` validates exact 1-to-1 parity (`109` registered handlers in `com.cinepulse..` controllers against `spec-section7-endpoints.txt` covering Sections `7.1`, `7.2`, `7.3`, `7.3A`, `7.4`) with zero missing, duplicate, or undocumented endpoints, and `AuthorizationMatrixIT` covers all `12` Prompt #15 routes (`1` public, `3` authenticated, `8` admin).

---

## Prompt #16 Decisions (2026-12-06)

1. **Synthetic Poster & Theater Image URLs (`V100__dev_seed_data.sql`):**
   - Uses non-resolving synthetic `.invalid` URLs (`https://placehold.invalid/posters/<slug>.svg` and `https://placehold.invalid/theaters/venue-<n>.svg`) so zero real brands, third-party CDNs, or copyrighted assets are referenced; the React frontend will handle image load failure cleanly with built-in gradient poster fallbacks.

2. **Price Formula & Trigger-Compliant Scenario Sequencing (`PricingService` Parity):**
   - `V100__dev_seed_data.sql` materializes all `show_seats.price` rows using `ROUND(shows.base_price * seat_categories.default_multiplier, 2)` matching `PricingService.calculateSeatPrice` (`HALF_UP` scale-2), and executes all seed scenarios strictly through `HOLD -> payment PENDING -> SUCCESS/FAILED/CANCELLED/TIMED_OUT -> CONFIRMED/CANCELLED/EXPIRED -> ticket ACTIVE -> VOIDED -> refund INITIATED -> PROCESSED` without disabling or bypassing any V1 triggers.

3. **Optional Scenarios Included (`CP-DEMO-ZERO-E01`, Additional Customer Accounts & Monitor Samples):**
   - Included `CP-DEMO-ZERO-E01` (`₹90.00` base show + `₹9.00` convenience fee with `FLAT100` clamped to `₹99.00` -> `₹0.00` `CONFIRMED` booking, zero `refunds` row) while keeping exact `4` active spec coupons (`WELCOME20`, `FLAT100`, `WEEKEND15`, `IMAX50`).
   - Seeded `5` additional fictional customer accounts (`diya@`, `rohan@`, `meera@`, `kabir@`, `ananya@cinepulse.local`, all `whatsapp_opt_in = FALSE`) alongside `admin@cinepulse.local` and `aarav@cinepulse.local`, generating `36` deterministic reviews across `18` `NOW_SHOWING` movies plus `4` clearly labelled `DEMO-WA-SAMPLE-*` monitor notifications (`SENT`, `FAILED`, `DELIVERY_UNKNOWN`, `SKIPPED_NO_CONSENT`).

4. **Module Boundary & Fail-Fast Key Guard (`DemoTicketBootstrapRunner`):**
   - Placed `@Profile({"dev", "local"}) DemoTicketBootstrapRunner` in `com.cinepulse.ticket` using `JdbcTemplate` (querying settled `CONFIRMED` + `SUCCESS` bookings lacking `tickets`), `BookingRepository`, `TicketRepository`, and `QrTokenService`, avoiding any dependency on `com.cinepulse.payment` (`ArchitectureTest` acyclic check stays green).
   - If `APP_TICKET_HMAC_KEYS` lacks the active key version when invoked directly (unit-tested in `DemoTicketBootstrapUnitTest`), the runner logs a clear `WARN` and skips cleanly without inventing keys (`FailFastModeValidator` separately enforces `32+` byte secrets during full non-smoke app boot).

5. **Dev Seed Relative Date Window & Reseed Procedure:**
   - All `shows` timestamps and `movies.release_date` values are computed relative to `NOW() AT TIME ZONE 'Asia/Kolkata'` during the initial `V100` migration (spanning today through `+5` days, including `22:45 -> 01:15+1` cross-midnight slots). Upcoming demo shows expire naturally after roughly 7 days; re-seeding requires tearing down the local database volume (`docker compose -f infra/docker-compose.yml down -v`) and restarting the dev stack.

---

## Prompt #14.1 Addendum Decisions (2026-12-06)

1. **HTTP 5xx Outcome Classification ("spec wins over Prompt #13 text"):**
   - Resolved the conflict between Prompt #13's HTTP 5xx wording and `research/bms_dbms.txt` Section 9.5.2 (line 2369), Section 6 module 9 (lines 581, 585), and Section 10 (line 2419): **spec wins over Prompt #13 text**.
   - `MetaWhatsAppClient` now classifies HTTP `500..599` from Meta Graph API `POST /messages` as `NotificationStatus.DELIVERY_UNKNOWN` with `autoRetrySafe = false` (`providerStatus = "unknown"`), halting automatic retries cleanly without risking duplicate WhatsApp sends; HTTP `429` and proven pre-connect transport failures remain `FAILED` with `is_auto_retry_safe = true` while `retry_count < 3`.
   - Verbatim spec comparison and before/after table documented in `docs/progress/part-14-addendum-quotes.md`.

2. **Missing Admin List Filters Implemented:**
   - `GET /api/v1/admin/bookings` (`AdminBookingController` + `BookingLifecycleService`): added optional `from` and `to` (`@DateTimeFormat(iso = ISO.DATE)`) interpreted as inclusive `Asia/Kolkata` local dates (`from 00:00:00 IST` through `to + 1 day 00:00:00 IST` exclusive), rejecting `from > to` with `400 BAD_REQUEST` (`INVALID_DATE_RANGE`).
   - `GET /api/v1/admin/refunds` (`AdminRefundController` + `RefundService`): added optional `refundRef` (case-insensitive SQL LIKE prefix match with `\`, `%`, `_` escaped) and `refundMode` (`MOCK` only; any non-`MOCK` value rejects with `400 BAD_REQUEST` / `INVALID_REFUND_MODE`).

3. **Prompt #12–#14 Coverage Matrices & Edge Assertions:**
   - Mapped every Prompt #12, #13, and #14 requirement (`#1–#24`) to exact backend test classes, methods, and assertions in `docs/progress/part-12-coverage.md`, `docs/progress/part-13-coverage.md`, and `docs/progress/part-14-coverage.md` (`0` `MISSING` rows), backed by `AdminBookingAndRefundFiltersIT`, updated `WhatsAppClientUnitTest`/`WhatsAppTestWorkerFencingAndRecoveryIT`/`AdminNotificationMonitorAndRetryIT`, `BookingPostPaymentAndCancelIT`, and `NotificationReadUnitTest`.

---

## Prompt #17 Decisions (2026-12-07)

1. **In-Memory Token Handling & Single-Flight Refresh (`WebAuthStorage`, `client.ts`, `AuthProvider`):**
   - Access tokens and CSRF tokens live strictly in JS memory (`WebAuthStorage` implementing `AuthStorage`, ready for Prompt #22's `CapacitorAuthStorage`); zero auth tokens are written to `localStorage`, `sessionStorage`, or JS-readable cookies (`localStorage` stores only the non-sensitive `cinepulse_selected_city` object).
   - `apiClient` (the single `axios.create` instance) performs single-flight silent refresh on `401` across concurrent requests (`refreshInFlight` promise queue), retries each failed caller once, and on refresh failure clears memory storage and routes to `/login?next=...` once per failure cycle.

2. **CSRF Precedence & Cookie Fallback (`withXSRFToken: false`):**
   - Disabled Axios's automatic browser `XSRF-TOKEN` cookie injection (`withXSRFToken: false`, empty `xsrfCookieName`/`xsrfHeaderName`) because Axios's XHR adapter otherwise overwrites `X-XSRF-TOKEN` with stale cookies after request interceptors run.
   - `client.ts` request interceptor explicitly prefers the in-memory `csrfToken` received from `/users/login` or `/users/refresh` JSON and falls back to `document.cookie` (`XSRF-TOKEN`, `Path=/`) after page reload before the first refresh.

3. **Two Minimal Backend Integration Fixes:**
   - **CSRF JSON + `Path=/` (`AuthDtos.WebLoginResponse`, `AuthController`):** Added `csrfToken` matching the `XSRF-TOKEN` cookie (`Path=/` already verified and tested) to both `POST /api/v1/users/login` and `POST /api/v1/users/refresh` responses, redacted `csrfToken` from `WebLoginResponse.toString()`, and asserted parity in `AuthWebCookieAndCsrfIT`.
   - **Clock-Drift-Safe Hold Countdown (`BookingDtos.HoldResponse`, `BookingDtos.BookingDetailDto`, `BookingService`, `BookingLifecycleService`):** Added `Instant serverTime` (using existing `dbNow` query — zero extra SQL) alongside `holdExpiresAt` on hold creation/replay and booking details so `useServerCountdown` calculates `holdExpiresAt - serverTime` without trusting client wall clock; verified in `BookingHoldAndSchedulerIT` and `BookingPostPaymentAndCancelIT`.

4. **Test-Only `devDependencies` Added (`frontend/package.json`):**
   - Added `msw` (HTTP request mocking via `msw/node` for Vitest single-flight, CSRF, auth, and notification tests) and `axe-core` (automated accessibility checks across layouts and UI primitives). Zero runtime dependencies added.

5. **Route Table & `RoutePlaceholder` Inventory (`frontend/src/routes/routeTable.ts`):**
   - Customer routes (`21` route patterns covering all 24 customer views; modals/sheets/inline steps attach to their parent routes):
     - Prompt #18: `/`, `/login`, `/register`, `/forgot-password`, `/reset-password`, `/movies`, `/movies/:id`, `/movies/:id/showtimes`, `/cinemas`, `/cinemas/:theaterId/shows`, `/shows/:showId/seats`
     - Prompt #19: `/checkout/:bookingId`, `/payment/:bookingId`, `/bookings`, `/bookings/:bookingId`, `/bookings/:bookingId/confirmation`, `/bookings/:bookingId/ticket`, `/profile`, `/offers`, `/notifications`, `/help`
   - Admin routes (`19` module routes matching Spec Section 5.1–5.19 + `/admin` index redirect to `/admin/dashboard`):
     - Prompt #20: `/admin/login`, `/admin/users`, `/admin/cities`, `/admin/metadata`, `/admin/movies`, `/admin/theaters`, `/admin/screens`, `/admin/seats`, `/admin/shows`
     - Prompt #21: `/admin/dashboard`, `/admin/bookings`, `/admin/payments`, `/admin/refunds`, `/admin/tickets/validate`, `/admin/coupons`, `/admin/reviews`, `/admin/audit-logs`, `/admin/reports`, `/admin/notifications`

---

## Prompt #18 Decisions (2026-12-07)

1. **`DATE_STRIP_DAYS = 7` Alignment:**
   - Used `DATE_STRIP_DAYS = 7` in `frontend/src/lib/date.ts` (matching the `"Proposed"` 7-day DateStrip in spec Section `4.10`/`4.11` and backend `cinepulse.booking.date-strip-days: 7` rather than the `[Observed]` 6-day Android screenshot reference).
   - Strip dates are formatted in `Asia/Kolkata` (`YYYY-MM-DD`) so day boundaries match the seeded theatre timezone.

2. **`startSeatSelection(show)` Handoff Contract:**
   - Implemented the final 1-argument `startSeatSelection(show)` signature in `frontend/src/features/showtimes/seatSelection.ts` accepting `{ showId, theatreName, movieTitle, startAtLocal, availableSeats, tierPriceSummary }`, wired to React Router via `registerSeatSelectionNavigator` inside `CustomerLayout`.
   - Marked with `TODO(#19)` to navigate directly to `/shows/${show.showId}/seats?count=2` until Prompt #19 replaces its body to open `SeatQuantityModal` (Section `4.12`).

3. **First-Visit City Requirement vs. Spec Auto-Default Ambiguity:**
   - Spec Section `4.1` item 12 mentions defaulting to the first `isPopular` city, whereas Spec Section `4.2` item 12 and Prompt #18 Step 2 state that if no city is selected, `CitySelectorModal` opens first and cannot be dismissed via `(X)` until a city is selected.
   - Followed Prompt #18 Step 2 + Spec Section `4.2`: `CityProvider` starts with `null` until chosen, `HomePage` opens `CitySelectorModal` immediately when `selectedCity === null`, and `CitySelectorModal` disables `(X)`/Escape/backdrop dismiss until the user picks a city (or confirms `"Detect Current Location"`).

4. **Safe External Trailer Handling (`MovieDetailPage`):**
   - Because dev seed data uses synthetic `.invalid` URLs and arbitrary external URLs should not be embedded in untrusted iframes, `"Watch Trailer"` opens an accessible modal with an external `"Open Trailer in New Tab"` link (`rel="noopener noreferrer"`) when `trailerUrl` is present, and stays disabled (`"Trailer unavailable"`) when null.

---

## Prompt #19 Decisions (2026-12-07)

1. **In-Memory Idempotency Keys & Checkout Draft Isolation (`idempotency.ts`, `checkoutDraftStore.ts`, `guestSeatSelection.ts`):**
   - UUID v4 idempotency keys (`crypto.randomUUID()` with `crypto.getRandomValues` fallback) are stored strictly in JS memory keyed per intended action (`hold:${showId}:${sortedSeatIds}` and `pay:${bookingId}:${method}:${couponCode}:${deliveryMode}:${outcome}`), reusing identical keys across retries/double-taps and clearing on completion or terminal outcome.
   - Checkout draft selections (`deliveryMode`, `couponCode`, `paymentMethod`) are stored in an in-memory `Map` + router state rather than Web Storage; ONLY non-sensitive guest seat selection (`{ showId, seatIds, targetCount }`) touches `sessionStorage` during `/login?next=...` redirects, and is cleared immediately after restoration/re-validation or booking confirmation.

2. **Bounded Live Polling & Shared Notification Badge Source (`SeatLayoutPage`, `BookingConfirmationPage`, `NotificationSyncContext`):**
   - Seat layout refreshes every `15s` strictly while `document.visibilityState !== 'hidden'`, dropping conflicted selected seats with a toast.
   - Confirmation page polls `GET /notifications/me?bookingId=...` every `3s` ONLY while the `WHATSAPP` row is in a non-final `TEST` state (`QUEUED`, `SENDING`, `ACCEPTED_BY_PROVIDER`, `SENT`), bounded to at most `10` poll cycles (`30s` max) and stopped immediately upon reaching a final status or unmount.
   - `CustomerLayout` and `NotificationsPage` share `NotificationSyncContext` so marking an `IN_APP` notification read updates the navbar bell badge immediately with zero divergent counts.

3. **FAQ Content Source (`HelpPage`) & Quick Cancel Trigger (`BookingsHistoryPage`):**
   - Because Spec Section `4.24` lists the 4 FAQ topic headings (`Demo Payments`, `WhatsApp Test Setup`, `2h Cancellation & Mock Refunds`, `M-Ticket QR Entry`) without verbatim answer paragraphs, concise original Q&A text was written directly from Spec Sections `4.16`, `4.18`, `4.21`, `9.4`, and `9.5` without inventing any policies beyond the spec.
   - Spec `4.19` notes a quick `"Cancel Booking"` trigger on eligible bookings, while `BookingSummaryDto` omits `canCancel` (which is computed on `BookingDetailDto` in `4.20`). `BookingsHistoryPage` surfaces quick `Cancel Booking` only on `UPCOMING` `CONFIRMED` bookings whose `ticketStatus === 'ACTIVE'`, letting `CancelBookingModal` invoke `PUT /bookings/{id}/cancel` cleanly and display exact backend eligibility errors (`400`/`409`) if venue/cutoff rules reject cancellation.

4. **Inline Payment Route vs. Separate Checkout + Payment Routes:**
   - Spec Sections `4.14` and `4.16` allow either an inline payment step or `/payment/:bookingId`. Implemented both `/checkout/:bookingId` (Booking Summary + `CouponBox`) and `/payment/:bookingId` (`PaymentPage`) cleanly per `routeTable.ts`, preserving the exact `useServerCountdown` hold timer across both steps.

---

## Prompt #20 Decisions (2026-12-07)

1. **Admin Login Route & Non-Admin Session Handling (`/admin/login`):**
   - Kept canonical `/admin/login` route (`AdminLoginPage` inside `AuthLayout`) using `POST /api/v1/users/login` + redirecting `ADMIN` users to safe internal `/admin/*` `next` targets (default `/admin/dashboard`), while updating `routeTable.ts` so `/admin/dashboard` (`5.2`) belongs to Prompt #20.
   - Added `options?: { redirectTo?: string | null }` to `AuthProvider.logout` so logging in with a `USER` account on `/admin/login` immediately calls `POST /users/logout` (`redirectTo: null`), displays `"This account does not have administrator access"` without redirecting to customer `/login` or retaining a `USER` session pretending to be admin, and routes `AdminLayout` Sign Out directly to `/admin/login`. `onAuthFailure` in `AuthProvider` likewise preserves `/admin/login?next=...` for `/admin/*` return paths.

2. **Show Scheduling `startAt` Timezone Payload Format (`AdminShowsPage`):**
   - Per Prompt #9 (`ShowService.parseStartAt`), `AdminShowsPage` displays the selected theatre's IANA timezone explicitly (`e.g., Asia/Kolkata`), collects a local date-time value (`YYYY-MM-DDTHH:mm`), and submits `startAt` as an **offset-free ISO-8601 local date-time string (`YYYY-MM-DDTHH:mm:00`)** so the backend resolves `ZonedDateTime` directly in `theater.timezone` without ever relying on the browser's system timezone. Both `startAtLocal` and `startAtUtc` are displayed in the shows table.
   - Client-side end/cleaning-end times and category-multiplier price badges prior to creation are strictly labelled `"Informational"` / `"(estimate)"`, while post-creation modal summarizes authoritative server-computed `tierPrices[]` and UTC timestamps.

3. **Intentional Omission of Show Cancel Action (`AdminShowsPage`):**
   - Per Prompt #20 Step 3.10, `PUT /api/v1/admin/shows/{id}/cancel` (`Cancel Show` action button/confirm) is intentionally **omitted** from `AdminShowsPage` in Prompt #20 and deferred to Prompt #21 alongside the booking/refund management suite (`5.11`–`5.13`).

4. **Spec vs. DDL / Backend Constraint Ambiguities Resolved Without Schema Drift:**
   - **`movie_cast.photoUrl` (5.6):** Spec/Prompt #20 text mentions a photo URL column in cast rows, whereas `V1__baseline.sql` (`movie_cast`) and `CatalogDtos.MovieCastRequest` only define `{ personName, roleType, characterName, displayOrder }` (documented in Prompt #8). `MovieCastEditor` strictly implements those 4 DDL/DTO fields and never fabricates an unsupported `photoUrl` property.
   - **Bulk Seats Column Range (5.9):** Spec table prose notes `colTo (<= 30)` while `CatalogDtos.BulkSeatsRequest` and `SeatService` allow any `1 <= colFrom <= colTo` capped at `MAX_BULK_SEATS_PER_REQUEST = 100`. `AdminSeatsPage` validates `1 <= colFrom <= colTo` and `colTo - colFrom + 1 <= 100` matching the backend API, with a hint noting typical cinema rows `1–30`.
   - **Seat Categories Delete (5.9):** `AdminSeatController` provides `GET`, `POST`, and `PUT` for `/admin/seat-categories` with no `DELETE` endpoint; `AdminSeatsPage` provides Create and Edit accordingly.
   - **Role Change Optional `reason` (5.3):** `UserDtos.ChangeUserRoleRequest` allows optional `reason`; `AdminUsersPage` renders it as an optional audit input (`reason?: string`) and never sends `actorAdminId`.


---

## Prompt #21 Decisions (2026-12-07)

1. **`jsqr` Runtime Dependency & Scanner Cooldown (`QrCameraScanner`):**
   - Installed `jsqr` (`^1.4.0`, the single pre-approved runtime dependency in Prompt #21) for pure-JS canvas QR decoding fallback when `window.BarcodeDetector` is unavailable (e.g., WebViews / Firefox / Android WebView fallback).
   - Configured default scan cooldown `cooldownMs = 3000` (`3s`) to prevent accidental duplicate submissions when a patron holds a ticket in front of the gate camera, while always stopping all `MediaStreamTrack` tracks on camera disable, tab change, and component unmount.

2. **Show Cancellation UI (`5.10` in `AdminShowsPage`):**
   - Added `Cancel Show` -> `ConfirmDialog` -> `PUT /api/v1/admin/shows/{id}/cancel`, rendering the server's `ShowCancelResult` breakdown (`showStatus`, `cancelledBookings`, `refundedBookings`, `zeroAmountBookings`, `skippedUsedTickets`, `failures[]`) and exposing `"Re-run for failures"` strictly when `failures.length > 0`.

3. **Backend Filter Parity Gaps Handled Client-Side (No Backend Edits):**
   - Per Prompt #21 constraint ("No backend edits"), checked actual Spring controller query parameters and preserved backend contracts:
     - **Payments (`5.12`, `AdminPaymentController`):** Backend accepts `paymentStatus`, `method`, `from`, `to`, `page`, `size` (no `transactionRef` param); `AdminPaymentsPage` provides client-side filtering over the loaded page by `transactionRef` / `bookingReference`.
     - **Audit Logs (`5.17`, `AdminAuditController`):** Backend accepts `actorUserId`, `entityType`, `from`, `to`, `page`, `size` (no `action` param); `AdminAuditLogsPage` provides client-side filtering over loaded rows by `action`.
     - **Notifications (`5.19`, `AdminNotificationController`):** Backend accepts `deliveryMode`, `status`, `bookingReference`, `page`, `size` (no `channel` param); `AdminNotificationsPage` provides client-side filtering over loaded rows by `channel` (`WHATSAPP` / `IN_APP`).

4. **Security & Privacy Invariants Enforced:**
   - Raw `qrPayload` strings are never persisted to `localStorage`/`sessionStorage` or rendered in result cards / `Recent Scans`, and the manual QR field clears immediately upon submission.
   - `AdminNotificationsPage` surfaces only the public `AdminConfigSummary` flags (`whatsappMode`, `paymentMode`, `graphApiVersion`, `testEnabled`, `liveEnabled`) with zero secrets, keeps `ACCEPTED_BY_PROVIDER` labeled `"Accepted by provider"`, requires both `reason` and `confirmDuplicateRisk` on `DELIVERY_UNKNOWN` retries, and forbids retry actions on `MOCK` rows (`"MOCK - no external send"`).
   - Report CSV downloads (`SHOWS_REVENUE`, `OCCUPANCY`, `MOVIES_REVENUE`) stream via authenticated Axios `responseType: 'blob'` (Bearer token in `Authorization` header, never in URL) honoring the server's `Content-Disposition` filename.


---

## Developer Convenience & Unreachable-Server Error Handling (2026-12-07)

1. **One-Command Local Startup / Shutdown (`scripts/dev-up.{ps1,sh}`, `scripts/dev-down.{ps1,sh}`):**
   - Root cause of the `502` / `"Unable to load cities — An unexpected error occurred while processing your request."` symptom at `http://localhost:5173` was that the backend on port `8080` was stopped while Vite (`5173`) and Compose (`postgres`, `redis`) were up.
   - Added `scripts/dev-up.{ps1,sh}` and `scripts/dev-down.{ps1,sh}` reusing `infra/scripts/create-dev-secrets.*` (generates git-ignored 64-char hex DB & `JWT_SECRET`/`REFRESH_TOKEN_PEPPER`/`APP_TICKET_HMAC_KEYS` secrets once, never prints them) and `infra/scripts/dev-env.*`, launching Spring Boot (`dev`, `PAYMENT_MODE=MOCK`, `WHATSAPP_MODE=MOCK`, port `8080`) and Vite (`5173`) cleanly in the background, and stopping servers + Compose (`docker compose stop`, preserving volumes) in `dev-down`.

2. **Proxy Gateway & Network Error Normalization (`frontend/src/lib/errors.ts`):**
   - Updated `normalizeApiError` so network errors, `ECONNREFUSED`, and non-ProblemDetail `502`/`503`/`504` responses (such as Vite's dev proxy returning `502` when port `8080` is down) return `SERVER_UNREACHABLE_MESSAGE` (`"Cannot reach the CinePulse server. Make sure the backend and Docker are running, then try again."`) with `isNetworkError: true`, while preserving generic messages for real `500` responses and structured RFC 9457 `ProblemDetail` payloads (such as backend `503` pool shedding).

---

## Prompt #22 Decisions (2026-12-07)

1. **Pinned Capacitor 8 Stack & `CAP_ENV` Build-Time Debug vs. Release Switch:**
   - Added exact pinned dependencies in `frontend/package.json`: `@capacitor/core@8.6.2`, `@capacitor/android@8.6.2`, `@capacitor/app@8.1.2`, `@capacitor/status-bar@8.0.4`, `@aparajita/capacitor-secure-storage@8.0.1` (runtime) and `@capacitor/cli@8.6.2` (devDependency).
   - Configured `frontend/capacitor.config.ts` with `appId: 'com.cinepulse.app'`, `appName: 'CinePulse'`, `webDir: 'dist'`, and `server.androidScheme: 'https'`. `server.cleartext` and `android.allowMixedContent` are `true` **only** when `process.env.CAP_ENV === 'debug'` and `false` otherwise.
   - `frontend/vite.config.ts` enforces `capacitorReleaseHttpsGuard()`: when running `vite build` with `CAP_ENV` set to anything other than `'debug'` or `'web'`, `VITE_API_BASE_URL` MUST begin with `https://` or the build aborts with `[Capacitor Release Guard]`.

2. **Capacitor 8 Plugin API Differences Observed in Installed SDKs:**
   - **`@aparajita/capacitor-secure-storage@8.0.1`:** `SecureStorage.setKeyPrefix(...)` throws `StorageErrorType.missingPrefix` if given an empty/blank prefix (`definitions.d.ts` `v8.0+`). `CapacitorAuthStorage` calls `setKeyPrefix('cinepulse_auth_')` before the first Keystore read/write.
   - **`@capacitor/status-bar@8.0.4`:** `setOverlaysWebView` and `setBackgroundColor` are documented as `"Not available on Android 15+"` (`API 35+`); `initNativeStatusBar` always applies `StatusBar.setStyle({ style: 'DARK' })` (light status bar icons on `#333545`) and wraps `setOverlaysWebView` + `setBackgroundColor('#333545')` in `.catch(() => undefined)` so Android 15+ devices never throw.
   - **`@capacitor/android@8.6.2` (`BridgeWebChromeClient`):** Automatically handles WebView `PermissionRequest` for `android.webkit.resource.VIDEO_CAPTURE` by requesting `Manifest.permission.CAMERA` at runtime and calling `request.grant(...)`; no extra camera Capacitor plugin is required beyond declaring `<uses-permission android:name="android.permission.CAMERA" />` in `AndroidManifest.xml` and checking/surfacing friendly Settings recovery via `prepareScannerCameraAccess()` when `QrCameraScanner` starts.

3. **Mobile Authentication, Keystore Two-Phase Crash Recovery & Concurrent Refresh Hardening:**
   - Access tokens stay strictly in JS memory (`CapacitorAuthStorage.accessToken`, never written to `localStorage`, `sessionStorage`, or Keystore); only the rotating refresh token is written to Android Keystore. `getCsrfToken()` returns `null` on native and `apiClient` skips `X-XSRF-TOKEN` injection on native.
   - `CapacitorAuthStorage.rotateRefreshToken` uses two-phase staging (`refresh_token_next` -> `refresh_token` -> remove `refresh_token_next`), while `getRefreshToken()` checks and promotes any orphaned `refresh_token_next` so a process kill mid-rotation recovers cleanly on next launch.
   - Added slow-straggler single-flight hardening to `frontend/src/api/client.ts`: if a queued request failed with `401` using an outdated `Bearer` token after another request already completed rotation, `apiClient` retries once with the fresh token without firing a duplicate `/mobile/auth/refresh` (which would otherwise look like token reuse under strict rotation).

4. **Android Manifests, Cleartext Verification Whitelist & Versioning:**
   - `android/app/src/main/AndroidManifest.xml` explicitly sets `android:usesCleartextTraffic="false"` and declares `INTERNET` + `CAMERA`. Debug cleartext (`network_security_config.xml` permitting `10.0.2.2`, `localhost`, `127.0.0.1`) lives strictly under `android/app/src/debug/` so release builds never include cleartext network configs.
   - `android/app/build.gradle` derives `versionCode` and `versionName` programmatically from `../../package.json`.
   - `frontend/scripts/verify-android-config.mjs` allows benign XML namespace prefixes (`http://www.w3.org/`, `http://schemas.android.com/`, `http://schemas.xmlsoap.org/`) and only the exact portless/pathless SSR URL fallback literal `'http://localhost'` bundled by `react-router`/`axios`, while rejecting any `http://localhost:<port>`, `http://localhost/<path>`, `http://10.0.2.2...`, or leaked secret env identifiers (`JWT_SECRET`, etc.).

5. **Backend Integrity & Honest Security / Host Constraints:**
   - **Zero backend changes:** `MobileAuthController` (`/api/v1/mobile/auth/{login,refresh,logout}`) and `MobileAuthAndOriginIT` remain untouched.
   - **Honest Origin Limitation:** Checking WebView `Origin` (`https://localhost`) on `/api/v1/mobile/auth/**` blocks browser XSS origins (`http://localhost:5173`), but HTTP `Origin` headers cannot cryptographically attest a genuine unmodified APK binary (Play Integrity attestation is out of scope).
   - **Host Environment Note:** Full Android SDK (`platforms;android-36`, `build-tools`, Android Studio) is not installed on this Windows host (only WinGet `Google.PlatformTools` `adb.exe` + JDK 21 are present), so `gradlew.bat assembleDebug` / `assembleRelease` and physical/emulator device checks remain `NOT EXECUTED` with exact setup/run commands documented in `README.md`.

---

## Prompt #14.1 Revised Addendum Complete Decisions (2026-12-07)

1. **HTTP 5xx Classification Verified ("spec wins over Prompt #13 text"):**
   - Re-verified `MetaWhatsAppClient`, `WhatsAppClientUnitTest`, `WhatsAppTestWorkerFencingAndRecoveryIT` (also covering `MISSING_WAMID` at worker/DB level alongside `429`, `503`, `400`, `READ_TIMEOUT`), and `docs/progress/part-14-addendum-quotes.md`: `HTTP 5xx` persists `DELIVERY_UNKNOWN` with `is_auto_retry_safe = FALSE`.

2. **Remaining Spec-Listed Server-Side Admin Filters & Frontend Wiring (Fix B):**
   - **`GET /api/v1/admin/bookings`:** Already supported `status`, `showId`, `ref`, `from`, `to`; added optional `bookingReference` alias per Spec Section `5.11` (`ref` takes priority) and added `from > to` inline error guard on `AdminBookingsPage.tsx`.
   - **`GET /api/v1/admin/refunds`:** Already supported `refundStatus`, `refundMode`, `bookingId`, `refundRef`; exposed visible `Refund Mode` `<Select>` control on `AdminRefundsPage.tsx`.
   - **`GET /api/v1/admin/payments`:** Added server-side `transactionRef` (case-insensitive prefix `LOWER(p.transaction_ref) LIKE ? ESCAPE '\'`, max 64 chars) and `paymentMode` (`MOCK` only; non-`MOCK` rejected `400 INVALID_PAYMENT_MODE`). Removed compensating client-side `txSearch`/`useMemo` filtering from `AdminPaymentsPage.tsx` and wired `paymentMode` + `transactionRef` into `listAdminPayments`.
   - **`GET /api/v1/admin/audit-logs`:** Added server-side `action` filter (`^[A-Za-z0-9_.:-]+$` up to 100 chars -> else `400 INVALID_ACTION_FILTER`; uppercase prefix `UPPER(al.action) LIKE ? ESCAPE '\'`). Removed compensating client-side `actionFilter`/`useMemo` filtering from `AdminAuditLogsPage.tsx` and wired `action` into `listAdminAuditLogs`.
   - **`GET /api/v1/admin/notifications`:** Added server-side `channel` filter (`IN_APP` | `WHATSAPP`; non-enum values rejected `400 INVALID_NOTIFICATION_CHANNEL`). Removed compensating client-side `filteredRows`/`useMemo` filtering from `AdminNotificationsPage.tsx` and wired `channel` into `listAdminNotifications`.

3. **Deterministic Fix for `WhatsAppReconciliationMatrixAndConcurrencyIT.concurrentTenWebhookPostsAndTenReconcilersApplyOrIgnoreEveryEventExactlyOnceWithoutDeadlock` (Fix C):**
   - **Root Cause (Non-Deterministic Under Spec 9-State Matrix):** When the 10 signed webhook HTTP requests (`sent`, `delivered`, `failed`, `read`, etc.) ran concurrently alongside 10 reconcilers, `postSignedWebhook` triggered immediate reconciliation upon HTTP commit. If the `failed` (`1733510004`) HTTP request committed before `delivered` (`1733510002`) / `read` (`1733510005`), the reconciler legitimately transitioned `ACCEPTED_BY_PROVIDER -> FAILED` per the spec's 9-state matrix (`FAILED` ignores subsequent `DELIVERED`/`READ` until manual retry). Thus the final status was genuinely non-deterministic under interleaved commit order, not a reconciler defect.
   - **Fix:** Separated concurrency into Stage 1 (10 concurrent webhook event persistence threads collapsing 10 payloads into 8 distinct `WHATSAPP_WEBHOOK_EVENT` rows cleanly via `uq_al_dedup_key`, zero deadlocks) followed by Stage 2 (10 concurrent reconciler threads racing `FOR UPDATE` + `SKIP LOCKED`), asserting deterministic `READ` final status, zero deadlocks, and `totalReconciledMarkers == 8` (every event applied or ignored strictly once). Verified `20/20` consecutive runs.

4. **Prompt #12–#14 Coverage Completeness (`part-12/13/14-coverage.md`):**
   - Strengthened `BookingPostPaymentAndCancelIT` (`allows_cancellation=false` customer `PUT /cancel -> 400`, `EXPIRED` ticket retrieval `-> 409`) and `WhatsAppTestWorkerFencingAndRecoveryIT` (`MISSING_WAMID` worker/DB assertions) and updated `part-12/13/14-coverage.md` (`0` `MISSING` rows).

---

## Android Verification, Bug Fixes & RunnerIT Port-8080 Closure (2026-12-07)

1. **Capacitor Native `withCredentials: false` Fix (`frontend/src/api/client.ts`):**
   - **Root Cause Found on Emulator:** On Capacitor Android (`Origin: https://localhost`) talking cross-origin to `http://10.0.2.2:8080/api/v1`, `apiClient` unconditionally sent `withCredentials: true`, causing Chromium CORS to reject `/api/v1/cities` because `CorsConfig.java` intentionally sets `allowCredentials=false` on `/api/v1/**` and `/api/v1/mobile/**` (cookies are Web-only; mobile uses Bearer access tokens + Keystore JSON refresh).
   - **Fix & Test:** Configured `withCredentials: !isNative()` and forced `config.withCredentials = false` when `isNative() || activeAuthStorage instanceof CapacitorAuthStorage`, with regression test in `frontend/src/test/apiClient.test.ts`.

2. **Capacitor `SecureStorage.then()` Proxy Fix (`frontend/src/platform/CapacitorAuthStorage.ts`):**
   - **Root Cause Found on Emulator:** Returning `mod.SecureStorage` directly from `async resolveDefaultSecureStorage()` triggered Promise thenable unwrapping (`mod.SecureStorage.then`) on Capacitor's `Proxy`, throwing `"SecureStorage.then()" is not implemented on android` and leaving `AuthProvider` stuck on `"Verifying your session…"`.
   - **Fix & Test:** Wrapped `@aparajita/capacitor-secure-storage` methods in a plain object `{ setKeyPrefix, getItem, setItem, removeItem }` inside `resolveDefaultSecureStorage()`, with a Proxy `.then()` regression test in `frontend/src/test/capacitorMobile.test.tsx`.

3. **Backend `RunnerIT` Port-8080 Collision Fix (`backend/src/test/java/com/cinepulse/db/RunnerIT.java`):**
   - **Root Cause:** `RunnerIT` passed `Map.entry("server.port", "0")` via `SpringApplicationBuilder.properties(props)` (`defaultProperties`, lowest precedence), which `application.yml`'s `server.port: 8080` overrode, colliding whenever port `8080` was occupied.
   - **Fix & Verification:** Passed `--server.port=0` to `.run("--server.port=0")` (command-line precedence) in `RunnerIT` while keeping runtime `application.yml` (`server.port: 8080`) untouched. Verified `mvnw.cmd -B clean verify` passes (`79` Surefire + `199` Failsafe = `278/278`) while the dev backend actively listens on port `8080`.

---

## Prompt #23 Decisions (2026-12-07)

1. **E2E Orchestration & Origin Alignment (`scripts/e2e-{up,down}.{ps1,sh}`, `frontend/playwright.config.ts`):**
   - Added idempotent `scripts/e2e-up.{ps1,sh}` (recreates Compose volumes via `docker compose down -v`, boots `postgres` + `redis`, starts Spring Boot `dev` with configurable `-HoldMinutes`, `-WhatsappMode`, and `-WhatsappGraphBaseUrl`, plus `--cinepulse.security.login-rate-limit-per-minute=100` for sequential E2E runs) and `scripts/e2e-down.{ps1,sh}`.
   - Standardized Playwright `baseURL` and Vite `--host` on `http://localhost:5173` (matching `CorsConfig` / `OriginGuardFilter`, which intentionally reject `http://127.0.0.1:5173`).

2. **Security Regression & System Concurrency Choices:**
   - Implemented `SecurityRegressionIT` (MockMvc over real Testcontainers PG 16 + Redis 7) and `SystemConcurrencyAndConsistencyIT` (`200` HTTP hold attempts across `2` shows + `50` concurrent payments/cancellations/sweeps + SQL integrity audit) using `AbstractSpringFoundationIT` so all suites execute uniformly under `.\mvnw.cmd -B clean verify`.
   - Observed `DEF-01` (`NoResourceFoundException` returning `500` instead of `404` in `GlobalExceptionHandler`) and logged it for Prompt #24 without altering product code inside Prompt #23.

## Prompt #27 — Owner-Approved Deviations (D1–D5)
1. **D1 (Compulsory WhatsApp & Real Test Sending):** WhatsApp number (E.164) + explicit consent compulsory at registration and checkout (`POST /payments/simulate` returns `400 WHATSAPP_NUMBER_REQUIRED` when missing). Real sending runs via Meta WhatsApp Cloud API in `TEST` mode (`LIVE` remains disabled), falling back to `MOCK` when credentials are absent.
2. **D2 (Phone Push Notifications):** Implemented as Firebase Cloud Messaging (FCM) push notifications to the Android APK via transactional outbox + worker (no SMS). Booking/payment is never rolled back by a WhatsApp or push failure.
3. **D3 (TMDB Real Movie Catalogue):** Movies, posters (`w500`), backdrops (`w1280`), cast photos (`w185`), trailers, Indian certifications, genres, and languages imported from TMDB (`region=IN`) with CDN hot-linking and required TMDB attribution in footer & Help page. Theatres, screens, shows, seats, and prices remain fictional/generated.
4. **D4 (Schema Additions via `V3__upgrade_program.sql` & `V101__dev_seed_expansion.sql`):** Added `movies.tmdb_id`, `movies.backdrop_url`, `movies.metadata_source`, `movies.metadata_updated_at`, `movie_cast.photo_url`, `user_watchlist`, `user_preferences`, and `device_push_tokens` in `db/migration/common/V3__upgrade_program.sql` with least-privilege `cinepulse_app` grants, and expanded dev seed data in `db/migration/dev/V101__dev_seed_expansion.sql` (without modifying `V1`, `V2`, or `V100`).
5. **D5 (Secrets Isolation):** TMDB, Meta WhatsApp, Firebase credentials, and owner test phone numbers reside exclusively in git-ignored `infra/secrets/` or environment variables.


## Prompt #28 Decisions (Owner-Approved Deviations)

1. **D1 — 15-Day Advance Booking Window:**
   - Advance booking window is `15` calendar days INCLUDING today (`today` through `today + 14`) measured in the theatre's local timezone (overrides spec Section 4.11's 6–7 days).
   - Configured via single property `cinepulse.booking.advance-booking-days` (default `15`), exposed to the frontend via `GET /api/v1/config/booking-window` returning `{ days, firstDate, lastDate }`.

2. **D2 — Showtime Density & Deterministic Distribution:**
   - Each cinema has 2–4 screens with 4–6 shows per screen per day (~10–20 shows per cinema per ordinary day) across Morning (`09:00–11:30`), Afternoon (`12:00–15:30`), Evening (`16:00–19:30`), Night (`20:00–22:30`), and optional Late Night (`23:00–00:45`).
   - Deterministic offsets by `(theaterId, movieId)` in 5-minute steps (no `random()`), varied formats/languages, and realistic pricing (2D base, 3D/IMAX/4DX surcharges, evening/weekend uplift).

3. **D3 — 10–15 Fictional Cinemas per Popular City:**
   - Every popular/supported city has 10–15 active fictional cinemas with real city localities, plausible street addresses, 2–4 screens, mixed formats, and `theaters.facilities` (`TEXT[]`). Uniqueness enforced per city by `(city_id, lower(name), lower(area))`. Smaller test cities (e.g., Aurangabad entries) may keep fewer cinemas.

4. **D4 — Validated YouTube Trailer URLs & Search Fallback:**
   - Never invent YouTube IDs. Valid trailer links (`watch`/`embed`/`shorts` URL or 11-char ID) normalize to `https://www.youtube.com/watch?v=<id>` (`trailerWatchUrl`).
   - Invalid seed URLs are set to `NULL` and fall back to `trailerSearchUrl` (`https://www.youtube.com/results?search_query=<title> official trailer`). Shared `TrailerButton` opens in a new tab / system browser without calling failing APIs.

5. **D5 — Geometric Seat View (POV) Approximation:**
   - Computed client-side from a documented auditorium geometry model (`W = 14m`, `screenBottom = 1.5m`, `screenHeight = 6m`, `firstRow = 5m`, `rowPitch = 1.0m`, `floorRake = 0.2m`, `seatPitch = 0.55m`, `eyeHeight = 1.1m`) and clearly labelled `"Approximate view"`. No new DB columns required.

6. **D6–D8 — Additive Migrations, Preserved Features & Demo Density:**
   - Schema additions go in `V6__prompt28_facilities_and_constraints.sql`, demo data in `V104__prompt28_cinemas_and_shows.sql`.
   - `cinepulse.demo.density` (`FULL` or `LIGHT`) controls seeded/scheduled show volume while keeping all integrity triggers enabled.
