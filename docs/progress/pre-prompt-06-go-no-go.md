# CinePulse — Pre-Prompt #6 Readiness & Go/No-Go Decision

**Updated:** 2026-12-04 (Final Pre-Prompt #6 Verification Gate)  
**Final Verdict:** **GO FOR PROMPT #6** *(All 15 acceptance criteria and all isolated Docker Compose PG 16, Redis 7, Spring Boot `dev`-profile, Flyway V1/V2, database catalog/grant, and regression gates passed with zero destructive actions.)*

---

## 1. Acceptance Criteria Status (Prompt Section 18)

| # | Criterion | Status | Evidence |
|---:|---|---|---|
| 1 | `fn_verify_seat_booking_coupling()` works for `bookings`, `booking_seats`, `show_seats` | **PASS** | Table-specific branches in `V1__baseline.sql`; 3 new branch regression tests passed (`57/57` Failsafe prior task) |
| 2 | All booking-seat coupling and lifecycle tests pass | **PASS** | `TriggersAndLifecycleIT` (`8/8`), `HoldExpiryAndConcurrencyIT` (`6/6`), `Section88IntegrityIT` (`13/13`) (verified prior task) |
| 3 | Global function default ACLs deny `PUBLIC` `EXECUTE` on new functions | **PASS** | Global `ALTER DEFAULT PRIVILEGES` in `01-init-roles.sh` & `V1`; verified via `FunctionInventoryAndAclIT.test84` and live `pg_default_acl` (`{cinepulse_migrator=X/cinepulse_migrator}`) in `cinepulse-audit-final-postgres` |
| 4 | Existing function ACLs match approved privilege matrix | **PASS** | `FunctionInventoryAndAclIT` (`5/5`), `RegistrationFunctionIT` (`5/5`), `RoleManagerFunctionIT` (`4/4`) + live `has_function_privilege` check in `cinepulse-audit-final-postgres` (`true,true,false,true`, `0` `PUBLIC` `EXECUTE`) |
| 5 | Maven Failsafe activated in normal build lifecycle | **PASS** | `maven-failsafe-plugin:3.6.1` configured in `backend/pom.xml` `<build><plugins>` |
| 6 | `clean verify` executes both Surefire and Failsafe | **PASS** | `.\mvnw.cmd -B clean verify` executed `7/7` Surefire + `57/57` Failsafe (`BUILD SUCCESS`, verified prior task) |
| 7 | SQLSTATE-based exception assertions verify DB rejection reasons | **PASS** | `SqlAssertions` validates SQLState `42501` and `P0001` in JDBC cause chains |
| 8 | `ReferenceDataIT` isolated & order-independent | **PASS** | Isolated DB `cinepulse_ref_<uuid>`; passed in both standard and reverse runs (`57/57`) |
| 9 | Genuine lock-order violations corrected | **PASS** | `FixtureBuilder.settleBookingSuccess`, `TriggersAndLifecycleIT`, `Section88IntegrityIT`, `HoldExpiryAndConcurrencyIT` |
| 10 | Five-tier grant matrix (`19/4/2/4/1`) verified | **PASS** | `GrantMatrixIT` (`5/5`), `Section88IntegrityIT.test117` (K1) + live catalog query in `cinepulse-audit-final-postgres` (`19\|4\|2\|4\|1`, `K1 = false,true,false,true`) |
| 11 | All existing & newly added DB tests pass | **PASS** | `57/57` Failsafe tests passed (`0` failures, `0` errors, `0` skipped, verified prior task) |
| 12 | PostgreSQL 16 + Redis 7 Compose & Spring Boot `dev` migration succeed | **PASS** | Isolated `cinepulse_audit_final` (`cinepulse-audit-final-postgres` `15432` & `cinepulse-audit-final-redis` `16379`) `healthy`; `.\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=dev` applied `V1` & `V2` (`success=t`), `/actuator/health` HTTP `200` (`UP`), `application-prod.yml` excludes `dev` |
| 13 | Frontend lint, tests & production build pass | **PASS** | `npm run lint`, `npm run test -- --run` (`1/1`), `npm run build` (`23` modules, verified prior task) |
| 14 | No secrets, unapproved schema changes or unrelated files | **PASS** | `research/bms_dbms.txt` unchanged (`377,553` bytes, `2,719` lines); zero secrets printed; audit stack stopped non-destructively (`docker compose ... stop`) |
| 15 | Unresolved design decisions documented | **PASS** | Recorded in `docs/progress/decisions.md` and `pre-prompt-06-remediation-report.md` |

---

## 2. Pre-Prompt #6 Hygiene & Open Decisions (Non-Blocking for Starting Prompt #6)

1. **Prompt #6 Config Item (`application.yml` Redis Binding):** Wire `spring.data.redis.host: ${REDIS_HOST:localhost}` and `spring.data.redis.port: ${REDIS_PORT:6379}` into `application.yml` (verified during isolated audit on port `16379` using `SPRING_DATA_REDIS_HOST`/`PORT`).
2. **Git Repository Initialization (Recommendation):** Parent Git (`C:/Users/ankus`) tracks zero files under `CinePulse/` (`?? CinePulse/`). Recommend running `git init` inside `C:\Users\ankus\CinePulse` with user approval before Prompt #6 feature work.
3. **Open Business / Schema Confirmations:**
   - Confirm retaining coupon usage on `CONFIRMED -> CANCELLED` (`Prompt #5` rule).
   - Confirm keeping Section 8.8 `BEFORE UPDATE` triggers on `show_seats`/`coupons` without adding extra `BEFORE INSERT` triggers.
   - Open Item `C13` (`fn_reconcile_next_whatsapp_webhook`): deferred to Java implementation.
