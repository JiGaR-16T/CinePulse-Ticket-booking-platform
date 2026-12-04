# CinePulse — Prompt #6 Step 0 Precheck & Step 1 Workspace Inspection

**Date:** 2026-12-04  
**Host OS / Shell:** Windows (`Windows_NT`), Windows PowerShell `5.1.26100.9818`  
**Branch / Commit:** `main` @ `01a843b0b49842327c7360a56ac8af458a93344d`

---

## 1. Step 0 Precheck Results (Existing Codebase Baseline)

| Gate | Command | Result | Observed Details |
|---|---|---|---|
| Backend full build & test suite | `.\mvnw.cmd -B clean verify` | **PASSED** (`exit 0`) | **Surefire:** `7/7` (`ArchitectureTest` 3, `ContextLoadsTest` 1, `DependencyCompatibilityTest` 3); **Failsafe (PG 16.16 Testcontainers):** `57/57` across 12 `*IT` classes (`ConstraintCatalogIT` 4, `FunctionInventoryAndAclIT` 5, `GrantMatrixIT` 5, `HoldExpiryAndConcurrencyIT` 6, `InitScriptIT` 2, `ReferenceDataIT` 1, `RegistrationFunctionIT` 5, `RoleManagerFunctionIT` 4, `SchemaMigrationIT` 3, `Section88IntegrityIT` 13, `TriggersAndLifecycleIT` 8, `ViewIT` 1); `0` failures, `0` errors, `0` skipped |
| Frontend lint | `npm run lint` | **PASSED** (`exit 0`) | `eslint .` clean |
| Frontend unit tests | `npm run test -- --run` | **PASSED** (`exit 0`) | `src/test/App.test.tsx`: `1/1` passed |
| Frontend production build | `npm run build` | **PASSED** (`exit 0`) | `tsc -b && vite build`, `23` modules transformed cleanly |

### Research Section 13 Test IDs Covered by Prompts #3–#5 (`57` Failsafe `*IT` Tests)
- **PostgreSQL 16 Bootstrap, 5-Tier Grants, Role Isolation & View (`#1–#3` extensions, `#12–#13`, `#36–#38`, `#43–#46`, `#53–#55`, `#57–#61`, `#64–#65`, `#67`, `#69`, `#83–#86`, `#104–#106`, `#108`):** `InitScriptIT`, `GrantMatrixIT`, `ViewIT`, `RegistrationFunctionIT`, `RoleManagerFunctionIT`, `FunctionInventoryAndAclIT`, `ReferenceDataIT`.
- **Payment, Refund, Ticket, Booking Fee/Financials, Review Sync, Hold Expiry & Concurrency (`#1–#11`, `#14`, `#25`, `#31–#32`, `#34`, `#70`, `#71` + `#71-SUPP`, `#99–#103`, `C1`):** `ConstraintCatalogIT`, `TriggersAndLifecycleIT`, `HoldExpiryAndConcurrencyIT`.
- **Section 8.8 Lifecycle, Coupling & Coupon Ledger Integrity (`#110–#117`, `EXPIRY_ATOMICITY`, `SUCCESS_PATH_REPLAY`, `3` table-branch regression tests):** `Section88IntegrityIT`.

### Open Questions Carried Over from `docs/progress/decisions.md`
1. **Open Item `C13` (`fn_reconcile_next_whatsapp_webhook`):** Prose-only in Section 6.9 (`line 591`), zero SQL DDL -> deferred to Java `WhatsAppWebhookReconciler` in notification prompt.
2. **Coupon Usage on `CONFIRMED -> CANCELLED`:** Prompt #5 retains coupon usage without restoring `used_count` / `coupon_usage`; awaits user confirmation.
3. **`BEFORE INSERT` Hardening on `show_seats` & `coupons`:** Prompt #5 enforces Section 8.8 `BEFORE UPDATE` triggers without adding extra `BEFORE INSERT` triggers; awaits user confirmation.
4. **Prompt #6 Config Item (`application.yml` Redis Binding):** `application.yml` currently omits `spring.data.redis.host`/`port` mapping to `REDIS_HOST`/`REDIS_PORT` -> addressed in Prompt #6.

---

## 2. Step 1 Workspace Inspection (Pre-Implementation State)

### 2.1 Existing Java Packages & Classes (`backend/src/main/java/com/cinepulse`)
- Root: `CinepulseApplication.java` (`@SpringBootApplication`).
- Existing empty module packages (containing `package-info.java` only):
  `admin`, `auth`, `booking`, `catalog`, `common`, `config`, `coupon`, `notification`, `payment`, `pricing`, `refund`, `review`, `show`, `ticket`, `user`.

### 2.2 Existing Configuration & Migration Files
- `application.yml`: sets `server.port=8080`, `spring.application.name=cinepulse-backend`, `spring.mvc.problemdetails.enabled=true`, `spring.datasource` (`${DB_URL}`, `${DB_USER}`, `${DB_PASSWORD}`), `spring.jpa.hibernate.ddl-auto=none` (to be changed to `validate` + `open-in-view: false` in Prompt #6), `spring.flyway` (`${DB_URL}`, `${FLYWAY_USER}`, `${FLYWAY_PASSWORD}`, `locations: classpath:db/migration/common`), `management.endpoints.web.exposure.include=health,info`.
- `application-dev.yml`: `spring.flyway.locations: [classpath:db/migration/common, classpath:db/migration/dev]`.
- `application-prod.yml`: `spring.flyway.locations: [classpath:db/migration/common]`.
- `src/test/resources/application-foundation-smoke.yml`: excludes JDBC, DataSource, Flyway, Hibernate JPA, Data JPA, Data Redis, and DB/Redis HealthContributor auto-configurations so `ContextLoadsTest` and `DependencyCompatibilityTest` run without PostgreSQL or Redis.
- Migrations: `V1__baseline.sql` (30 tables, 16 functions, 17 non-internal triggers, `vw_city_show_schedule`, 5-tier + K1 grants) and `V2__reference_roles.sql` (`USER`, `ADMIN`). Left completely untouched.

### 2.3 Dependencies Verified in `backend/pom.xml` (Spring Boot `4.2.0` Parent)
- No POM additions needed: `spring-boot-starter-{webmvc, validation, security, security-oauth2-resource-server, data-jpa, data-redis, flyway, actuator, test, webmvc-test, security-test, testcontainers}`, `flyway-database-postgresql:12.11.0`, `postgresql:42.7.14`, `springdoc-openapi-starter-webmvc-ui:3.2.1`, `io.github.resilience4j:resilience4j-spring-boot4:2.4.0`, `testcontainers-junit-jupiter:2.0.5`, `testcontainers-postgresql:2.0.5`, `wiremock-standalone:3.13.2`, `archunit-junit5:1.5.1`.

### 2.4 Spec Reconciliation Findings (`research/bms_dbms.txt`)
- **`dateStripDays` (Section 4.11, lines 276–278):** Observed BMS Android reference shows a 6-day DateStrip (`10_theatre_showtimes.png`), while CinePulse Section 4.11 explicitly defines a **`7-Day Horizontal DateStrip`** (`[Proposed CinePulse Design]`). Therefore `cinepulse.booking.date-strip-days` defaults to `7`.
- **Rate Limiter Fallback Policy (Prompt #6 Step 5 Decision):** `RateLimiter` defaults to `failClosed=false` (fail-open: log + allow when Redis is down), with an explicit `failClosed=true` overload/option available for sensitive endpoints such as login if configured in Prompt #7.
- **Jackson 3 Package Space (`tools.jackson.*`):** Boot `4.2.0` uses Jackson `3.1.8` (`tools.jackson.databind.json.JsonMapper`, `tools.jackson.databind.DeserializationFeature`, `JsonMapperBuilderCustomizer` or configured mapper) alongside Hibernate 7 / Jakarta EE 11.
