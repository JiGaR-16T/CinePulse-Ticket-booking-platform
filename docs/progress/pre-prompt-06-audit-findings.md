# CinePulse — Pre-Prompt #6 Audit Findings

**Audit Date:** 2026-12-03 / 2026-12-04  
**Policy:** Every runtime finding below is directly observed from live Docker Desktop (`29.10.1`) + PostgreSQL `16-alpine` Testcontainers (`2.0.5`) execution (`54` `*IT` tests via `maven-failsafe-plugin:3.6.1`) and direct `psql` diagnostics. No schema migrations, security permissions, POM build hooks, or test assertions were altered without user approval.

---

## Summary Counts

- **Critical:** 3
- **High:** 4
- **Medium:** 3
- **Low / Open Items:** 4

---

## Critical Findings

### [CRITICAL-01] PL/pgSQL Runtime Crash in `fn_verify_seat_booking_coupling()` (`V1__baseline.sql` Line `1305`)
- **Evidence (Observed Live in PostgreSQL 16):**
  `V1__baseline.sql` line `1305`:
  ```sql
  v_target_bk_id := CASE WHEN TG_TABLE_NAME = 'bookings' THEN NEW.id ELSE NEW.booking_id END;
  ```
  In PostgreSQL 16 PL/pgSQL, a `CASE` expression binds **both** `NEW.id` and `NEW.booking_id` against the active trigger table's `NEW` record:
  - Firing on `booking_seats` fails at `COMMIT` with: `ERROR: record "new" has no field "id"`.
  - Firing on `bookings` (`fn_release_expired_holds` / booking status update) fails with: `ERROR: record "new" has no field "booking_id"`.
- **Runtime Impact:** Caused **all 21 test errors** (`HoldExpiryAndConcurrencyIT`: `6/6`, `TriggersAndLifecycleIT`: `7/8`, `Section88IntegrityIT`: `8/10`) and blocks every booking hold / seat-coupling transaction.
- **Proposed Fix (Awaiting Approval):** Replace the `CASE` assignment in `fn_verify_seat_booking_coupling()` (`V1__baseline.sql` line `1305`) with `IF TG_TABLE_NAME = 'bookings' THEN v_target_bk_id := NEW.id; ELSE v_target_bk_id := NEW.booking_id; END IF;`.

### [CRITICAL-02] `ALTER DEFAULT PRIVILEGES ... IN SCHEMA public REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC` Leaves `PUBLIC` `EXECUTE` Enabled in PostgreSQL 16
- **Evidence (Observed Live in `FunctionInventoryAndAclIT.test84` & Direct `psql` Probe on `postgres:16-alpine`):**
  - `infra/postgres/01-init-roles.sh` line `88` and `V1__baseline.sql` line `25` execute:
    `ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator IN SCHEMA public REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;`
  - Direct verification in `postgres:16-alpine` confirms this statement inserts **0 rows** into `pg_default_acl` (`defaclobjtype = 'f'`), because in PostgreSQL `ALTER DEFAULT PRIVILEGES ... IN SCHEMA <name> REVOKE ...` is a no-op when no `pg_default_acl` entry exists yet for that schema.
  - Consequently, `CREATE FUNCTION public.fn_tmp_acl_probe_...()` executed by `cinepulse_migrator` retains `PUBLIC` `EXECUTE` (`FunctionInventoryAndAclIT.test84_defaultPrivilegesLockDownNewFunctions`: `expected: 0 but was: 1`).
  - Verified on `postgres:16-alpine` that `ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;` (or first `GRANT EXECUTE ON FUNCTIONS TO cinepulse_migrator` in `SCHEMA public`, then `REVOKE ... FROM PUBLIC`) writes `{cinepulse_migrator=X/cinepulse_migrator}` into `pg_default_acl` and strips `PUBLIC` `EXECUTE` from newly created functions.
- **Proposed Fix (Awaiting Approval):** Update `infra/postgres/01-init-roles.sh` and `V1__baseline.sql` to lock down default function `EXECUTE` properly (`GRANT EXECUTE ON FUNCTIONS TO cinepulse_migrator` before `REVOKE ... FROM PUBLIC`, and/or global `FOR ROLE cinepulse_migrator`).

### [CRITICAL-03] `maven-failsafe-plugin` Not Declared in `backend/pom.xml` (`*IT.java` Silently Skipped by `mvnw verify`)
- **Evidence:**
  - `backend/pom.xml` lines `133–139` declare only `spring-boot-maven-plugin` inside `<build><plugins>`.
  - `.\mvnw.cmd -B clean verify` executed **7** `*Test.java` tests (`ArchitectureTest`: 3, `ContextLoadsTest`: 1, `DependencyCompatibilityTest`: 3) and exited `0` without running any of the **54** `*IT.java` tests.
  - Only explicit CLI invocation (`.\mvnw.cmd -B test-compile failsafe:integration-test failsafe:verify`) discovered and executed the `12` `*IT.java` classes (`54` `@Test` methods), immediately surfacing `14` failures and `21` errors.
- **Proposed Fix (Awaiting Approval):** Declare `maven-failsafe-plugin` (`integration-test` + `verify` goals) in `backend/pom.xml` `<build><plugins>` (using `-DskipITs` when running non-Docker unit builds).

---

## High Findings

### [HIGH-01] Spring Framework 7.1 Exception-Type Mismatches in `12` `*IT` Assertions
- **Evidence (Observed Live in Failsafe XML Stack Traces):**
  - **11 permission-denial tests** (`FunctionInventoryAndAclIT`: `test85`, `test86`; `GrantMatrixIT`: `test57`, `test58`, `test12_13`, `test36_37_38`; `RegistrationFunctionIT`: `test57_58`, `test65`; `RoleManagerFunctionIT`: `test45_53_54_67`; `Section88IntegrityIT`: `test117`; `ViewIT`: `test69`) asserted `PermissionDeniedDataAccessException`. PostgreSQL correctly rejected every call with SQLState `42501` (`insufficient_privilege`), which Spring Framework 7.1's `SQLStateSQLExceptionTranslator` maps to **`BadSqlGrammarException`** (class `'42'`).
  - **1 deferred-trigger commit test** (`Section88IntegrityIT.test113_seatLifecycleAndDeferredCoupling` line `235`) asserted `DataAccessException` on `APP_TX.executeWithoutResult(...)` when deferred trigger `fn_verify_seat_booking_coupling` rejected mismatched ownership at `COMMIT`. Spring's `DataSourceTransactionManager.doCommit()` wraps unmapped commit-time `PSQLException` (`P0001`) in **`TransactionSystemException`**.
- **Proposed Fix (Awaiting Approval):** Assert root `PSQLException` SQLState (`"42501"` for permission denials; `"P0001"` + `"Seat coupling violation"` in cause chain for deferred commit rejection) via strict assertion helpers — never relaxing checks to generic `Exception`.

### [HIGH-02] Shared-Container Test Isolation Failure in `ReferenceDataIT`
- **Evidence (Observed Live):** `ReferenceDataIT.rolesContainOnlyUserAndAdminAndUsersTableIsEmpty` failed (`expected: 0 but was: 18`) because all `12` `*IT` classes share the static `AbstractPostgresIT.POSTGRES` container, and earlier `*IT` classes insert test users before `ReferenceDataIT` executes.
- **Proposed Fix (Awaiting Approval):** Verify `V2__reference_roles.sql` empty-`users` invariant either in a clean migrated container/database (`InitScriptIT` / `ReferenceDataIT` isolated container) or run an independent read-only check before user-mutating suites.

### [HIGH-03] Global Lock Order (`bookings -> show_seats -> tickets -> payments -> refunds -> coupons`) Deviations in DB Tests & `FixtureBuilder`
- **Evidence (Spec Section 9.2 vs Test Code):**
  - `TriggersAndLifecycleIT.test71` (lines `201–207`) and `test71Supp` (lines `234–254`) update `show_seats` -> `tickets` -> (`refunds`) -> `bookings` (despite line `200`'s comment claiming global lock order).
  - `FixtureBuilder.settleBookingSuccess` (lines `282–344`) inserts/updates `payments` and `coupons` before locking/updating `bookings` and `show_seats`.
  - `Section88IntegrityIT.test110` (lines `51–55`, `68–72`, `84–88`), `test112` (lines `200–204`), and `test116` (lines `451–455`, `471–483`) update `show_seats` (or `payments`/`coupons`) before `bookings`.
- **Proposed Fix (Awaiting Approval):** Align all multi-table helper/test transactions with strict `bookings -> show_seats -> tickets -> payments -> refunds -> coupons` lock ordering.

### [HIGH-04] Git Repository Root Mis-Scoped Above Workspace
- **Evidence:** `.git` does not exist inside `C:\Users\ankus\CinePulse`; `git rev-parse --show-toplevel` resolves to `C:/Users/ankus` (`?? ./`).
- **Proposed Action:** Run `git init` inside `C:\Users\ankus\CinePulse` before Prompt #6 commits.

---

## Medium Findings

1. **`[MEDIUM-01]` `trg_show_seats_enforce_lifecycle` Fires `BEFORE UPDATE` Only (`V1__baseline.sql` line `1240`):** No `BEFORE INSERT` guard enforces `status = 'AVAILABLE'` and `NULL` hold metadata on row creation (coupling is still checked at commit by deferred `trg_show_seats_verify_coupling`).
2. **`[MEDIUM-02]` `coupons.used_count` Initial `0` Value Not Guarded on `INSERT`:** `trg_coupons_protect_used_count` (`BEFORE UPDATE`) and `trg_coupons_verify_ledger` (`AFTER UPDATE OF used_count`) do not execute on `INSERT INTO coupons`.
3. **`[MEDIUM-03]` Broken Host Machine `JAVA_HOME`:** Machine `JAVA_HOME` is `C:\Program Files\Eclipse Adoptium\jdk-21.0.13.1-hotspot` (missing), whereas JDK 21 lives at `C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot`.

---

## Low Findings & Open Items

1. **`[LOW-01]` Index Count Drift:** Earlier notes cite `25` explicit indexes, whereas `V1__baseline.sql` lines `452–477` define **26** `CREATE [UNIQUE] INDEX` statements (plus `excl_shows_screen_no_overlap`).
2. **`[LOW-02]` Open Item C13:** `fn_reconcile_next_whatsapp_webhook` has no SQL DDL in spec Section 8.5/8.6 (prose-only at line `591`); deferred to Java `WhatsAppWebhookReconciler`.
3. **`[LOW-03]` Coupon Restoration on `CONFIRMED -> CANCELLED`:** Spec is silent on restoring `used_count` / deleting `coupon_usage` on cancellation; Prompt #5 retains coupon usage pending explicit confirmation.
4. **`[LOW-04]` Spec Path Reference Drift:** Prompts #1–#5 reference `docs/research/bms_dbms.txt`; Revised Prompt #1 placed the unmodified spec at `research/bms_dbms.txt`.
