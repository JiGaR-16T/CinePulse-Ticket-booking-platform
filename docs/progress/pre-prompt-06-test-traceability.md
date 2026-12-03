# CinePulse — Pre-Prompt #6 Test & Requirement Traceability Matrix

**Updated:** 2026-12-04 (Post-Remediation Final Verification)  
**Policy:** Every result below reflects actual executed commands and Surefire/Failsafe XML reports observed after the final edits.

---

## 1. Executed Commands & Observed Outcomes

| Check | Command | Executed? | Result | Observed Counts / Evidence |
|---|---|---|---|---|
| Docker Connectivity | `docker run --rm hello-world` | **YES** | **PASSED** | Engine `29.10.1`, Desktop `4.101.0`, Compose `v5.8.1`, `MemTotal = 1.915 GiB` |
| Compose Static Config | `docker compose -f infra/docker-compose.yml config` | **YES** | **PASSED** | Exit `0` |
| Backend Full Build (`Surefire` + `Failsafe`) | `.\mvnw.cmd -B clean verify` | **YES** | **PASSED** | **Surefire:** `7/7` (`3` classes); **Failsafe:** `57/57` (`12` classes); **`0` failures, `0` errors, `0` skipped** |
| Failsafe Reverse Order Check | `.\mvnw.cmd -B failsafe:integration-test failsafe:verify -DrunOrder=reversealphabetical` | **YES** | **PASSED** | `57/57` passed (`0` failures, `0` errors, `0` skipped) in `25.808 s` |
| Frontend ESLint | `npm run lint` | **YES** | **PASSED** | Exit `0` |
| Frontend Vitest | `npm run test -- --run` | **YES** | **PASSED** | `1` file, `1` test passed (`src/test/App.test.tsx`) |
| Frontend Build | `npm run build` | **YES** | **PASSED** | `tsc -b && vite build` (`23` modules, `dist/` built) |
| Shell & PowerShell Static Checks | `bash -n ...` + CR check; `[Parser]::ParseFile` | **YES** | **PASSED** | `bash -n` exit `0`, `has_CR=False` on all 4 `.sh` files; `0` `.ps1` parse errors |
| Secret `.gitignore` Check | `git check-ignore -v ...` | **YES** | **PASSED** | All 4 `infra/secrets/*.txt` ignored cleanly |
| Isolated Compose PG 16 + Redis 7 + `dev` Boot (`cinepulse_audit_final`) | `docker compose -p cinepulse_audit_final ... up -d --wait`, `.\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=dev`, `psql`, `redis-cli`, `docker compose ... stop` | **YES** | **PASSED** | `cinepulse-audit-final-postgres` (`15432`, `healthy`) + `cinepulse-audit-final-redis` (`16379`, `healthy`, `PING=PONG`, `256 MB`, `noeviction`, `NX` lock); `V1` & `V2` applied (`success=true`); `Actuator /actuator/health` HTTP `200` (`UP`); catalog (`30/16/17`, `19/4/2/4/1`, `K1`, `0` `PUBLIC` fn `EXECUTE`) verified; containers stopped non-destructively |

---

## 2. Surefire Unit/Smoke Results (`backend/target/surefire-reports/`, `7/7` Passed)

| Test Class | Tests | Passed | Failures | Errors | Skipped | Time (s) |
|---|---:|---:|---:|---:|---:|---:|
| `com.cinepulse.ArchitectureTest` | 3 | 3 | 0 | 0 | 0 | 4.103 |
| `com.cinepulse.ContextLoadsTest` | 1 | 1 | 0 | 0 | 0 | 13.000 |
| `com.cinepulse.DependencyCompatibilityTest` | 3 | 3 | 0 | 0 | 0 | 3.376 |
| **Total Surefire (`*Test.java`)** | **7** | **7** | **0** | **0** | **0** | — |

---

## 3. Failsafe PostgreSQL 16 Testcontainers Results (`backend/target/failsafe-reports/`, `57/57` Passed)

| Test Class | Tests | Passed | Failures | Errors | Skipped | Scope Verified Live on PG `16.16` |
|---|---:|---:|---:|---:|---:|---|
| `ConstraintCatalogIT` | 4 | 4 | 0 | 0 | 0 | Constraints, `26` indexes + `excl_shows_screen_no_overlap`, C1 `chk_coupons_used_le_limit`, `#70` `ON DELETE RESTRICT` |
| `FunctionInventoryAndAclIT` | 5 | 5 | 0 | 0 | 0 | `16` functions / `17` triggers owned by `cinepulse_migrator`, `#83`, `#46`, `#84` (global default ACL + behavioural `42501`), `#85`, `#86` |
| `GrantMatrixIT` | 5 | 5 | 0 | 0 | 0 | 5-tier matrix (`19/4/2/4/1`), `23` seqs vs revoked `users_id_seq`/`roles_id_seq`, `#12–#13`, `#36–#38`, `#57–#58` (`42501`) |
| `HoldExpiryAndConcurrencyIT` | 6 | 6 | 0 | 0 | 0 | `#99–#103` (`fn_release_expired_holds` 5-col `ResultSetMetaData`, 0-seat hold, payment vs sweeper, cancel vs 2 sweepers, expired reclaim) + 10-thread race |
| `InitScriptIT` | 2 | 2 | 0 | 0 | 0 | `pg_trgm`, `btree_gist`, `pgcrypto`, `scram-sha-256`, `PUBLIC` `CONNECT` = 0, `#43–#44`, `#55` |
| `ReferenceDataIT` | 1 | 1 | 0 | 0 | 0 | Order-independent isolated DB V1+V2 migration -> `roles = [ADMIN, USER]`, `users = 0` |
| `RegistrationFunctionIT` | 5 | 5 | 0 | 0 | 0 | `#57–#61`, `#64–#65`, `#108` (`fn_register_customer`, `42501` denial, BCrypt-12 regex) |
| `RoleManagerFunctionIT` | 4 | 4 | 0 | 0 | 0 | `#45`, `#53–#54`, `#67`, `#104–#106` concurrency (`42501` denial, deadlock-free demotion, monotonic `authz_version`) |
| `SchemaMigrationIT` | 3 | 3 | 0 | 0 | 0 | Flyway V1+V2 `validate`, idempotent re-migrate, exact `30` domain tables |
| `Section88IntegrityIT` | 13 | 13 | 0 | 0 | 0 | `#110–#117` (lifecycle, C2/C3 financial guard, coupling `P0001`, 6-thread mixed load, 8-thread coupon race, ledger parity, K1), `EXPIRY_ATOMICITY`, `SUCCESS_PATH_REPLAY`, + **3 new `bookings` / `booking_seats` / `show_seats` trigger-branch regression tests** |
| `TriggersAndLifecycleIT` | 8 | 8 | 0 | 0 | 0 | `#1–#11`, `#14`, `#25`, `#31–#32`, `#34`, `#70`, `#71`, `#71-SUPP`, `trg_reviews_sync` |
| `ViewIT` | 1 | 1 | 0 | 0 | 0 | `#69` `vw_city_show_schedule` (`security_invoker = true`, app `SELECT`, `role_manager` `42501`) |
| **Total Failsafe (`*IT.java`)** | **57** | **57** | **0** | **0** | **0** | **Executed via `.\mvnw.cmd -B clean verify` (`0` skipped, `0` disabled)** |

---

## 4. Research Section 13 Status (`#1–#117`)

- **Executed & Passed Live on PostgreSQL `16.16` (57 `*IT` tests):** DB `#1–#3`, `#12–#14`, `#25`, `#31–#32`, `#34`, `#36–#38`, `#43–#46`, `#53–#55`, `#57–#61`, `#64–#65`, `#67`, `#69–#71` (`+ #71-SUPP`), `#83–#86`, `#99–#106`, `#108`, `#110–#117`, `trg_reviews_sync`, `C1`, `EXPIRY_ATOMICITY`, `SUCCESS_PATH_REPLAY`, + 3 trigger-branch regression tests.
- **Not Executed (Blocked by Windows Docker Desktop File Sharing):** `#107` Compose `01-init-roles.sh` + Spring `dev`-profile / Redis 7 runtime verification.
- **Deferred to Prompts #6+ (Not Yet Implemented):** `#4–#6` / `#26–#27` / `#30` (Frontend/Playwright/Capacitor), `#15–#23` / `#72–#82` (Outbox/WhatsApp/C13 Java reconciler), `#24` (Showtime API), `#28–#29` / `#35` / `#66` / `#94–#98` (`V100` dev seed & `prod` isolation), `#33` / `#39–#42` / `#47–#52` / `#56` / `#62–#63` / `#68` / `#87–#93` / `#109` (Spring Services/Controllers/Security/JWT).
