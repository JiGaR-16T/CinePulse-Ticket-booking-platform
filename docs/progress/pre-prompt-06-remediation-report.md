# CinePulse — Pre-Prompt #6 Final Remediation & Verification Report

**Date:** 2026-12-04  
**Research Specification:** `research/bms_dbms.txt` (`v2.14 Final — Research Handoff`, `377,553` bytes, `2,719` lines, **unmodified**)  
**Scope:** Remediation of all defects surfaced during Pre-Prompt #6 live PostgreSQL 16 Testcontainers execution, Maven Failsafe discovery audit, test-isolation/lock-order audit, and non-destructive Compose check. (Prompt #6 **not** started.)

---

## 1. Defects Fixed & Root Causes

### 1.1 `[CRITICAL-01]` `fn_verify_seat_booking_coupling()` PL/pgSQL Record Field Error
- **File Modified:** `backend/src/main/resources/db/migration/common/V1__baseline.sql`
- **Root Cause:** `v_target_bk_id := CASE WHEN TG_TABLE_NAME = 'bookings' THEN NEW.id ELSE NEW.booking_id END;` caused PostgreSQL 16 PL/pgSQL to bind both `NEW.id` and `NEW.booking_id` regardless of which table fired the trigger (`bookings`, `booking_seats`, or `show_seats`), crashing at `COMMIT` with `ERROR: record "new" has no field "id"` / `"booking_id"` (`21` test errors).
- **Fix Applied:** Rewrote `fn_verify_seat_booking_coupling()` with three mutually exclusive table branches (`IF TG_TABLE_NAME = 'show_seats'`, `ELSIF TG_TABLE_NAME = 'booking_seats'`, `ELSIF TG_TABLE_NAME = 'bookings'`), preserving `SECURITY INVOKER`, `SET search_path = pg_catalog, public`, and `DEFERRABLE INITIALLY DEFERRED` coupling enforcement across all linked bookings and seats.
- **Regression Proof:** Added `couplingBranchBookingsSafelyValidatesBookingsNewId`, `couplingBranchBookingSeatsSafelyValidatesBookingSeatsNewBookingId`, and `couplingBranchShowSeatsSafelyValidatesShowSeatsWithoutBookingId` in `Section88IntegrityIT` — all passed.

### 1.2 `[CRITICAL-01B]` `fn_verify_coupon_usage_booking()` Stale Intermediate Row State at Deferred `COMMIT`
- **File Modified:** `backend/src/main/resources/db/migration/common/V1__baseline.sql`
- **Root Cause:** Discovered live during `Section88IntegrityIT.successPathReplayTenStepTransactionCommits`! Applying a coupon in Step 2 (`UPDATE bookings SET coupon_id = ...` while `status = 'HOLD'`) queued `trg_bookings_verify_coupon_usage` (`DEFERRABLE INITIALLY DEFERRED`) with `NEW.status = 'HOLD'`; at `COMMIT`, checking `NEW.status` instead of the current committed-to-tx row rejected the booking even after Step 6 confirmed it (`got HOLD`).
- **Fix Applied:** Updated both `coupon_usage` and `bookings` branches in `fn_verify_coupon_usage_booking()` to query the current row state (`public.bookings` and `public.coupon_usage`) at `COMMIT` time rather than stale intermediate `NEW` snapshots.
- **Proof:** `successPathReplayTenStepTransactionCommits` now passes cleanly.

### 1.3 `[CRITICAL-02]` PostgreSQL 16 Default Function Privileges (`PUBLIC` `EXECUTE` Leak)
- **Files Modified:** `infra/postgres/01-init-roles.sh`, `backend/src/main/resources/db/migration/common/V1__baseline.sql`, `FunctionInventoryAndAclIT.java`
- **Root Cause:** Schema-scoped `ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator IN SCHEMA public REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;` writes `0` rows into `pg_default_acl` in PostgreSQL 16 because global default function `EXECUTE` for `PUBLIC` cannot be undone via a schema-scoped `REVOKE` when no schema row exists.
- **Fix Applied:** Replaced with global `ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;` (no `IN SCHEMA public`, and no workaround `GRANT` to owner) in both `01-init-roles.sh` and `V1__baseline.sql`.
- **Proof:** Extended `FunctionInventoryAndAclIT.test84` to create a temporary function as `cinepulse_migrator`, verify `pg_proc.proacl` (`0` `PUBLIC` `EXECUTE`), verify runtime `42501` rejection for `APP_JDBC` and `ROLE_MANAGER_JDBC`, verify approved functions (`fn_register_customer`, `fn_release_expired_holds`, `fn_admin_change_user_role`) remain callable by intended roles, and drop the probe function. Passed (`#83–#86` all passed).

### 1.4 `[CRITICAL-03]` Maven Failsafe Activation
- **File Modified:** `backend/pom.xml`
- **Root Cause:** `maven-failsafe-plugin` was present in Boot parent `pluginManagement` (`3.6.1`) but omitted from `<build><plugins>`, causing `.\mvnw.cmd -B clean verify` to run only `7` `*Test` tests and silently skip all `*IT` tests.
- **Fix Applied:** Declared `maven-failsafe-plugin` (`integration-test` + `verify` goals, `<include>**/*IT.java</include>`) under `<build><plugins>` without setting `skipITs` by default (`-DskipITs` still works when explicitly chosen).
- **Proof:** Single command `.\mvnw.cmd -B clean verify` ran both `7` Surefire tests and `57` Failsafe tests with `0` failures, `0` errors, `0` skipped.

### 1.5 `[HIGH-01]` SQLSTATE-Based Exception Assertions
- **Files Created/Modified:** `SqlAssertions.java` (new), `FunctionInventoryAndAclIT.java`, `GrantMatrixIT.java`, `RegistrationFunctionIT.java`, `RoleManagerFunctionIT.java`, `ViewIT.java`, `TriggersAndLifecycleIT.java`, `Section88IntegrityIT.java`
- **Root Cause:** Spring Framework 7.1 maps PostgreSQL `42501` (`insufficient_privilege`) to `BadSqlGrammarException` and wraps commit-time deferred `P0001` exceptions in `TransactionSystemException`.
- **Fix Applied:** `SqlAssertions` walks the cause chain to locate the underlying `SQLException` and strictly asserts SQLState `"42501"` for all permission-denied tests and `"P0001"` + expected message fragment (`"Seat coupling violation"` / `"Coupon usage ..."`) for deferred commit rejections.

### 1.6 `[HIGH-02]` `ReferenceDataIT` Execution-Order Isolation
- **Files Modified:** `AbstractPostgresIT.java`, `ReferenceDataIT.java`
- **Root Cause:** Shared `AbstractPostgresIT.POSTGRES` container had 18 users inserted by sibling `*IT` classes before `ReferenceDataIT` checked `COUNT(users) = 0`.
- **Fix Applied:** `ReferenceDataIT` now creates an isolated temporary database (`cinepulse_ref_<uuid>`) inside the existing PostgreSQL 16 container (zero extra containers), applies the exact `01-init-roles.sh` DB grants/extensions/default-privileges and Flyway `V1`+`V2` migrations, verifies `roles = [ADMIN, USER]` and `users = 0`, and drops only that temporary DB in `finally`.
- **Proof:** Passed in both standard `clean verify` (`57/57`) and reverse-order execution (`57/57`).

### 1.7 `[HIGH-03]` Global Lock Acquisition Order (`bookings -> show_seats -> tickets -> payments -> refunds -> coupons`)
- **Files Modified:** `FixtureBuilder.java` (`settleBookingSuccess`), `TriggersAndLifecycleIT.java` (`test4_5_6`, `test71`, `test71Supp`), `Section88IntegrityIT.java` (`test110`, `test112`, `test116`), `HoldExpiryAndConcurrencyIT.java` (`test100`)
- **Fix Applied:** Acquired `SELECT ... FOR UPDATE` locks upfront in strict global lock order (`bookings -> show_seats (show_id, seat_id ASC) -> tickets -> payments -> coupons`) before executing legal DB state-machine transitions (`payments PENDING -> SUCCESS` before `bookings -> CONFIRMED` before `tickets -> ACTIVE`, etc.). Verified all triggers in `V1__baseline.sql` obey compatible lock ordering (`fn_enforce_full_refund_invariant`'s `FOR SHARE` on `payments` aligns when `payments` is locked prior to `refunds`).

---

## 2. Authoritative Object Counts & 5-Tier Grant Matrix Verification

- **Domain Tables:** `30` (`SchemaMigrationIT`: `3/3` passed)
- **Indexes:** `26` explicit `CREATE [UNIQUE] INDEX` (`V1__baseline.sql` lines `452–477`) + `1` `EXCLUDE USING gist` (`excl_shows_screen_no_overlap`)
- **View:** `1` (`vw_city_show_schedule`, `security_invoker = true`; `ViewIT`: `1/1` passed)
- **Functions (`16`) & Triggers (`17`):** Verified live via `FunctionInventoryAndAclIT.inventoryHasExpectedFunctionsAndTriggersOwnedByMigrator` (`16` functions, `17` triggers owned by `cinepulse_migrator`).
- **5-Tier `cinepulse_app` Grants (`19 / 4 / 2 / 4 / 1` = `30` tables, corrected from prior inventory typo):**
  - **Group A (`19`):** `cities`, `genres`, `languages`, `formats`, `movies`, `movie_genres`, `movie_languages`, `movie_formats`, `movie_cast`, `theaters`, `screens`, `screen_formats`, `seat_categories`, `seats`, `shows`, `show_seats` (K1 `UPDATE`), `coupons` (K1 `UPDATE`), `coupon_usage`, `reviews`.
  - **Group B (`4` — no `DELETE`):** `bookings`, `payments`, `refunds`, `notifications`.
  - **Group C (`2` — column `UPDATE`, no `DELETE`):** `users` (no `INSERT`), `tickets` (`INSERT` + `status/scanned_*/voided_at` `UPDATE`).
  - **Group D (`4` — append-only):** `booking_seats`, `booking_status_history`, `audit_logs`, `notification_delivery_attempts`.
  - **Group E (`1` — `SELECT` only):** `roles` (`V2` seeds `'ADMIN'`, `'USER'` only).
  - Verified live by `GrantMatrixIT` (`5/5` passed) and `Section88IntegrityIT.test117` (`K1` columns passed).

---

## 3. Isolated Docker Compose, Redis 7 & Spring Boot `dev`-Profile Verification (Final Gate)

1. **Docker Desktop File Sharing & Isolated Compose Stack (`cinepulse_audit_final`):**
   - Docker Desktop (`4.101.0`, Engine `29.10.1`, Compose `v5.8.1`, context `desktop-linux`) directory sharing is enabled (`infra/secrets/*.txt` `64` bytes + `infra/postgres/01-init-roles.sh` `3,656` bytes readable by `SYSTEM`, `Administrators`, `ANKUSH\ankus`).
   - Created standalone audit-only Compose config at `C:\Users\ankus\.gemini\antigravity\brain\f6ad52e7-07f3-4210-bb89-76565527a14b\scratch\docker-compose.audit-final.yml` (`cinepulse-audit-final-postgres` on `127.0.0.1:15432`, `cinepulse-audit-final-redis` on `127.0.0.1:16379`, volumes `cinepulse_audit_final_pgdata` & `cinepulse_audit_final_redisdata`, network `cinepulse_audit_final_network`), leaving original `infra/docker-compose.yml` and earlier `cinepulse-audit-redis` untouched.
   - **PostgreSQL `16-alpine` (`healthy`):** `PostgreSQL 16.16`, `password_encryption = scram-sha-256`, `pg_hba_file_rules` all `scram-sha-256`, extensions `btree_gist`, `pg_trgm`, `pgcrypto` in `public`, 3 non-superuser login roles (`cinepulse_migrator`, `cinepulse_app`, `cinepulse_role_manager`), `PUBLIC` `CONNECT = 0`, global `pg_default_acl` (`cinepulse_migrator|ns=0|type=f|acl={cinepulse_migrator=X/cinepulse_migrator}`), TCP login verified for all 3 roles + wrong password rejected (`exit 2`).
   - **Redis `7-alpine` (`healthy`):** `PING = PONG`, `maxmemory = 268435456` (`256 MB`), `maxmemory-policy = noeviction`, `save = 3600 1 300 100 60 10000`, `SET NX EX 3` mutual exclusion + TTL expiry verified.
   - **Spring Boot `dev` Profile (`.\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=dev`):**
     - Loaded secrets safely via dot-sourced `infra/scripts/dev-env.ps1` with process-level audit overrides (`DB_URL=jdbc:postgresql://127.0.0.1:15432/cinepulse_db`, `REDIS_PORT=16379`, plus `SPRING_DATA_REDIS_HOST=127.0.0.1` / `SPRING_DATA_REDIS_PORT=16379` because `application.yml` does not yet bind `${REDIS_HOST}` / `${REDIS_PORT}`).
     - Flyway (`cinepulse_migrator`) validated and applied `V1` (`baseline`, checksum `154273052`) and `V2` (`reference roles`, checksum `639445388`) cleanly (`success = true`); second run confirmed `Current version of schema "public": 2` / `up to date`.
     - App DataSource (`cinepulse_app`) connected via HikariCP (`READ_COMMITTED`), Tomcat started on port `8080`, `Started CinepulseApplication in 12.404 seconds`, `GET /actuator/health` returned HTTP `200` (`{"groups":["liveness","readiness"],"status":"UP"}`).
     - Post-migration catalog verified live (`30` domain tables, `16` functions, `17` non-internal triggers, `excl_shows_screen_no_overlap`, `vw_city_show_schedule` `security_invoker=true`, `roles=[ADMIN, USER]`, `users=0`, `19/4/2/4/1` grant matrix, `K1` columns, `0` `PUBLIC` function `EXECUTE`).
     - Stopped Spring Boot wrapper/child process and ran non-destructive `docker compose -p cinepulse_audit_final ... stop` (volumes preserved; no `down -v`).
2. **`JAVA_HOME` & Git Findings (Verified Read-Only):**
   - **User** `JAVA_HOME` is now `C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot` (`java.exe` exists; `Machine` `JAVA_HOME` unset).
   - `git -C "C:\Users\ankus" rev-parse --show-toplevel` = `C:/Users/ankus`; `git -C "C:\Users\ankus" ls-files CinePulse` = empty (`?? CinePulse/` untracked). Safest recommendation: run `git init` inside `C:\Users\ankus\CinePulse` once approved.
3. **Note for Prompt #6 (`application.yml` Redis Property Wiring):**
   - `application.yml` currently configures `spring.datasource` and `spring.flyway` placeholders (`${DB_URL}`, `${DB_USER}`, `${DB_PASSWORD}`, `${FLYWAY_USER}`, `${FLYWAY_PASSWORD}`), whereas `spring.data.redis.host` / `spring.data.redis.port` are not yet mapped to `${REDIS_HOST}` / `${REDIS_PORT}` (Prompt #6 config work).
4. **Section 12 `INSERT`-Time Hardening (Open Decision, No Unspecified DDL Added):**
   - Research Section 8.8 + Prompt #5 specify `trg_show_seats_enforce_lifecycle` (`BEFORE UPDATE`) and `trg_coupons_protect_used_count` (`BEFORE UPDATE`) without requiring `BEFORE INSERT` triggers. Deferred `trg_show_seats_verify_coupling` already rejects uncoupled `HOLD`/`BOOKED` `show_seats` rows at `COMMIT`. Potential bypasses (`INSERT INTO coupons` with `used_count > 0`, or simultaneous `INSERT` of `show_seats = BOOKED` with a `CONFIRMED` booking) remain documented in `decisions.md` for user decision.
5. **Coupon Restoration on `CONFIRMED -> CANCELLED` & `C13`:** Preserved retention rule (`coupon_usage` remains for `CONFIRMED`/`CANCELLED`) and `C13` Java deferral (`fn_reconcile_next_whatsapp_webhook` absent from spec DDL).
