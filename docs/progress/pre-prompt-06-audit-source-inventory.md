# CinePulse — Pre-Prompt #6 Audit Source & Object Inventory

**Audit Date:** 2026-12-03 / 2026-12-04  
**Workspace Root:** `C:\Users\ankus\CinePulse` (no nested `CinePulse\CinePulse` directory)  
**Research Specification:** `research/bms_dbms.txt` (`377,553` bytes, `2,719` lines, version `v2.14 Final — Research Handoff`, last modified `2026-12-03 22:20:05`, **unmodified**)  
**Audit Scope:** Prompts #1–#5 (Pre-Prompt #6 Gate)

---

## 1. Repository & Infrastructure File Inventory

| Area | File Path | Status / Notes |
|---|---|---|
| Research Spec | `research/bms_dbms.txt` | Present, readable, 2,719 lines (`377,553` bytes), unmodified |
| Root Config & Docs | `.gitignore`, `.gitattributes`, `.editorconfig`, `README.md` | LF enforced for `*.sh`, CRLF for `*.cmd/*.bat/*.ps1`; secrets ignored |
| Git State | `C:\Users\ankus\CinePulse` | **No local `.git` repository** (`git rev-parse --show-toplevel` resolves up to `C:/Users/ankus`) |
| Docker Infra | `infra/docker-compose.yml` (`1,679` bytes) | PostgreSQL `16-alpine` + Redis `7-alpine` (`noeviction`, `256mb`), bound to `127.0.0.1`; `docker compose config` exit `0` |
| PG Init Script | `infra/postgres/01-init-roles.sh` (`3,554` bytes) | LF-only (`has_CR=False`), `bash -n` exit `0`; updated to global `ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC` |
| Env & Secrets | `infra/.env.example`, `infra/secrets/{.gitignore,README.md}`, `infra/secrets/*.txt` (4 files, `64` bytes each) | All 4 `*.txt` files git-ignored (`git check-ignore` verified) |
| Helper Scripts | `infra/scripts/{create-dev-secrets,dev-env,verify-infra}.{sh,ps1}` | `bash -n` exit `0` & LF-only on `.sh`; `0` AST parse errors on `.ps1` |
| Backend Build | `backend/pom.xml`, `mvnw` / `mvnw.cmd`, `.mvn/wrapper/` | Spring Boot `4.2.0`, Java `21`, Flyway `12.11.0`, Testcontainers `2.0.5`; `maven-failsafe-plugin:3.6.1` active in `<build><plugins>` |
| Backend Config | `backend/src/main/resources/{application,application-dev,application-prod}.yml`, `backend/src/test/resources/application-foundation-smoke.yml` | `ddl-auto: none`; `foundation-smoke` excludes JDBC/Flyway/JPA/Redis |
| Backend Main | `backend/src/main/java/com/cinepulse/CinepulseApplication.java` + 15 module `package-info.java` | Skeleton packages only (no business controllers/services/entities yet) |
| Flyway Migrations | `backend/src/main/resources/db/migration/common/V1__baseline.sql`, `V2__reference_roles.sql` (`508` bytes, `10` lines) | `V1` contains schema, `26` indexes + exclusion, view, grants, `16` functions (fixed `fn_verify_seat_booking_coupling`, `fn_verify_coupon_usage_booking`, and global function default ACL), `17` triggers; `V2` seeds `USER` & `ADMIN` |
| Backend Tests | `3` `*Test.java` (`7` `@Test`) + `12` `*IT.java` (`57` `@Test`) + `3` support classes (`AbstractPostgresIT`, `FixtureBuilder`, `SqlAssertions`) | `64` `@Test` total; `0` `@Disabled`, `0` `Assumptions`; `.\mvnw.cmd -B clean verify` passed `7/7` Surefire + `57/57` Failsafe |
| Frontend | `frontend/package.json`, `vite.config.ts`, `.env.example`, `src/app/App.tsx`, `src/test/App.test.tsx` | React `19.3.1`, Vite `8.4.1`, TS `~6.0.3`, Tailwind `4.3.5`, Vitest `5.1.2`, ESLint `10.16.0` |
| Progress Docs | `docs/progress/{decisions.md,part-01..05 reports,pre-prompt-06-* reports}` | Pre-Prompt #6 audit reports updated with live Docker/Testcontainers findings |

---

## 2. Database Object Inventory (`V1__baseline.sql` & `V2__reference_roles.sql`)

### 2.1 Extensions (Installed in `public` by `01-init-roles.sh`, guarded in `V1__baseline.sql`)
- `pg_trgm`, `btree_gist`, `pgcrypto` (verified live in `InitScriptIT` and `ConstraintCatalogIT`).

### 2.2 Tables (`30` Domain Tables, Verified Live in `SchemaMigrationIT`) & 5-Tier `cinepulse_app` Grants (`19/4/2/4/1`)
- **Group A (`19`):** `cities`, `genres`, `languages`, `formats`, `movies`, `movie_genres`, `movie_languages`, `movie_formats`, `movie_cast`, `theaters`, `screens`, `screen_formats`, `seat_categories`, `seats`, `shows`, `show_seats` (K1 `UPDATE`: `price, status, held_by_user_id, hold_expires_at, version`), `coupons` (K1 `UPDATE`: `code, description, discount_type, discount_value, max_discount, min_order_amount, valid_from, valid_until, usage_limit, used_count, max_uses_per_user, is_active`), `coupon_usage`, `reviews`.
- **Group B (`4`):** `bookings`, `payments`, `refunds`, `notifications` (`SELECT, INSERT, UPDATE`; no `DELETE`).
- **Group C (`2`):** `users` (`SELECT` + column-`UPDATE`, no `INSERT`/`DELETE`), `tickets` (`SELECT, INSERT` + `UPDATE` on `status, scanned_at, scanned_by_user_id, voided_at`).
- **Group D (`4` append-only):** `booking_seats`, `booking_status_history`, `audit_logs`, `notification_delivery_attempts` (`SELECT, INSERT` only).
- **Group E (`1`):** `roles` (`SELECT` only; `V2` seeds `'USER'` and `'ADMIN'` only).

### 2.3 Indexes (`26` Explicit + `1` Exclusion), Views (`1`), Sequences (`25`), Functions (`16`), Triggers (`17`)
- Verified live in `FunctionInventoryAndAclIT.inventoryHasExpectedFunctionsAndTriggersOwnedByMigrator` (`16` functions, `17` triggers in `public`) and `ConstraintCatalogIT`.
- `vw_city_show_schedule` uses `WITH (security_invoker = true)`, `SELECT` granted to `cinepulse_app` only.
- `users_id_seq` and `roles_id_seq` revoked; remaining `23` sequences granted `USAGE, SELECT` to `cinepulse_app`.
