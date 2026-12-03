# CinePulse — Prompt #1 Stack-Compatibility Gate Report

**Date:** 2026-12-03  
**Host OS / Shell:** Windows (`Windows_NT`), Windows PowerShell 5.1  
**Research Spec:** `research/bms_dbms.txt` (`v2.14 Final — Research Handoff`, read-only, preserved unchanged)

---

## 1. Compatibility Gate Execution Summary

| Gate | Command | Result | Details |
|---|---|---|---|
| Backend build & tests | `.\mvnw.cmd -B clean verify` | **PASSED** (exit 0) | 7 tests run, 0 failures, 0 errors, 0 skipped (`ContextLoadsTest`: 1, `ArchitectureTest`: 3, `DependencyCompatibilityTest`: 3); packaged `cinepulse-backend-0.1.0-SNAPSHOT.jar` |
| Frontend clean install | `npm ci` | **PASSED** (exit 0) | 264 packages added from `package-lock.json`, 0 vulnerabilities |
| Frontend lint | `npm run lint` | **PASSED** (exit 0) | ESLint (`eslint .`) clean |
| Frontend unit test | `npm run test -- --run` | **PASSED** (exit 0) | 1 test file passed (1), 1 test passed (1) (`src/test/App.test.tsx`) |
| Frontend production build | `npm run build` | **PASSED** (exit 0) | `tsc -b && vite build` transformed 23 modules, built `dist/` cleanly |
| PostgreSQL 16 / Redis 7 integration | — | **NOT EXECUTED** | Out of scope for Prompt #1; `foundation-smoke` test profile excludes DataSource, Flyway, JPA, and Redis auto-configuration |

---

## 2. Target vs. Resolved Version Table

### Backend (Maven + Spring Boot 4.2.0 BOM)

| Component | Target Version | Resolved Version | Source / Management | Match Status |
|---|---|---|---|---|
| Java / JDK | JDK 21 | `21.0.13.1` (Temurin `21.0.13.1+2-LTS`) | Installed JDK | Exact match |
| Maven (via Wrapper `3.3.2`) | Maven Wrapper | Maven `3.9.9` | `.mvn/wrapper/maven-wrapper.properties` | Match |
| Spring Boot | `4.2.0` | `4.2.0` | Parent POM | Exact match |
| Spring Framework | (Boot 4.2.0 BOM) | `7.1.0` | Boot BOM | Managed match |
| Spring Security | `7.2.0` | `7.2.0` | Boot BOM | Exact match |
| Hibernate ORM | `7.4.15` | `7.4.15.Final` | Boot BOM | Exact match |
| Jackson (`tools.jackson.*`) | `3.1.8` | `3.1.8` (`jackson-annotations: 2.21`) | Boot BOM | Exact match |
| Nimbus JOSE JWT | (Boot 4.2.0 BOM) | `10.9.1` | Boot BOM (via `spring-security-oauth2-jose:7.2.0`) | Managed match |
| Springdoc OpenAPI | `3.2.1` | `3.2.1` (`springdoc-openapi-starter-webmvc-ui`) | Explicit property | Exact match |
| Flyway | `12.11.0` | `12.11.0` (`flyway-core`, `flyway-database-postgresql`) | Boot BOM | Exact match |
| PostgreSQL JDBC | (Boot 4.2.0 BOM) | `42.7.14` | Boot BOM | Managed match |
| Resilience4j | Latest compatible | `2.4.0` (`resilience4j-spring-boot4`) | Explicit property | Boot 4 compatible |
| Testcontainers | (Boot 4.2.0 BOM / `2.0.5`) | `2.0.5` (`testcontainers-junit-jupiter`, `testcontainers-postgresql`) | Boot BOM | Exact match |
| WireMock | Latest stable | `3.13.2` (`wiremock-standalone`) | Explicit property | Stable match (4.x is beta) |
| ArchUnit | Latest compatible | `1.5.1` (`archunit-junit5`) | Explicit property | Compatible with JUnit `6.1.3` |
| JUnit Jupiter | JUnit 5+ (Boot BOM) | `6.1.3` | Boot BOM | Managed by Boot 4.2.0 |

### Frontend & Capacitor 8

| Component | Target Version | Resolved / Verified Version | Notes / Match Status |
|---|---|---|---|
| Node.js | Current LTS / approved | `v26.7.0` | Approved by user |
| npm | With Node.js | `11.19.0` | Approved by user |
| React / React DOM | `19` | `19.3.1` | Exact major match |
| Vite | Latest compatible | `8.4.1` (`@vitejs/plugin-react@6.3.1`) | Compatible |
| TypeScript | Latest compatible | `6.0.3` (pinned `~6.0.3`) | **Flagged note:** Latest on npm is `7.0.2`, but `typescript-eslint@8.74.0` requires `<6.1.0`; `6.0.3` resolves with 0 peer errors |
| Tailwind CSS | `v4` | `4.3.5` (`@tailwindcss/vite@4.3.5`) | Exact major match |
| React Router | React Router | `react-router-dom@7.18.7` | Note: `react-router@8.5.3` also exists on npm; `react-router-dom@7.18.7` installed cleanly |
| Axios | Latest | `1.22.0` | Match |
| `qrcode.react` | Latest | `4.2.0` | Match (React 19 peer compatible) |
| Vitest | Latest | `5.1.2` (`jsdom@31.0.1`, `@testing-library/react@16.3.3`) | Match |
| ESLint | Latest | `10.16.0` | Match |
| `@capacitor/core` | `8.6.2` | Exists (`8.6.2` via `npm view`) | Exact pinned version verified (not installed yet) |
| `@capacitor/cli` | `8.6.2` | Exists (`8.6.2` via `npm view`) | Exact pinned version verified (not installed yet) |
| `@capacitor/android` | `8.6.2` | Exists (`8.6.2` via `npm view`) | Exact pinned version verified (not installed yet) |
| `@capacitor/app` | `8.1.2` | Exists (`8.1.2` via `npm view`) | Exact pinned version verified (not installed yet) |
| `@capacitor/status-bar` | `8.0.4` | Exists (`8.0.4` via `npm view`) | Exact pinned version verified (not installed yet) |
| `@aparajita/capacitor-secure-storage` | `8.0.1` | Exists (`8.0.1` via `npm view`) | Exact pinned version verified (not installed yet) |

---

## 3. Compatibility Findings & Notes

1. **Spring Boot 4.2.0 + Security 7.2.0 + Jackson 3.1.8 + Nimbus JOSE 10.9.1 + Springdoc 3.2.1 + Resilience4j 2.4.0 + ArchUnit 1.5.1** load and execute together cleanly in `foundation-smoke`.
2. **Boot 4 Modularity Verified:**
   - `@AutoConfigureMockMvc` moved to `org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc` (via `spring-boot-starter-webmvc-test`).
   - Boot 4's auto-configured JSON mapper is `tools.jackson.databind.json.JsonMapper`.
   - `DataSource`, `Flyway`, `HibernateJpa`, `DataJpaRepositories`, `DataRedis`, and their health contributor auto-configurations reside in modular `org.springframework.boot.<module>.autoconfigure.*` packages.
3. **No target major versions were changed or downgraded.** Only `typescript` was constrained to `~6.0.3` (instead of `7.0.2`) to satisfy `typescript-eslint@8.74.0` peer dependency `<6.1.0`.
