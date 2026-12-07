# CinePulse Prompt #23 Workspace Inspection

Date: 2026-12-07
Host OS: `Windows_NT` (Windows PowerShell 5.1)

---

## 1. Existing Test Suites & Counts

### Backend (`backend/src/test/java/com/cinepulse`)
- **Total Java test files:** `82` (`19` Surefire unit/slice/ArchUnit test classes, `57` Failsafe `*IT.java` integration test classes, `6` abstract base/helper classes).
- **Latest Verified Baseline Counts (`.\mvnw.cmd -B clean verify`):**
  - **Surefire (unit/slice/ArchUnit):** `79` tests (`0` failures, `0` errors, `0` skipped)
  - **Failsafe (`*IT` Testcontainers PG 16 / Redis 7 / MockMvc / WireMock):** `199` tests (`0` failures, `0` errors, `0` skipped)
  - **Total Backend:** `278` tests (`0` failures, `0` errors, `0` skipped)

### Frontend (`frontend/`)
- **Vitest Test Files:** `20` files (`19` under `frontend/src/test/*.test.*` + `frontend/scripts/verify-android-config.test.ts`).
- **Latest Verified Baseline Counts (`npm run test -- --run`):**
  - `20` test files, `82` tests (`0` failures, `0` skipped)
  - `npm run lint` (`eslint .`): `0` errors
  - `npx tsc --noEmit`: `0` errors
  - `npm run build`: `PASS`

### E2E (`frontend/e2e`)
- `frontend/e2e` does **not** exist yet (`Test-Path frontend/e2e` -> `False`).
- Playwright (`@playwright/test`) is not yet installed in `frontend/package.json`.

---

## 2. Spec & Infrastructure Readiness

- Research spec present at [research/bms_dbms.txt](file:///c:/Users/ankus/CinePulse/research/bms_dbms.txt) (Section 13 lines `2507–2599`, containing `#1–#117`).
- Local stack scripts [dev-up.ps1](file:///c:/Users/ankus/CinePulse/scripts/dev-up.ps1) and [dev-down.ps1](file:///c:/Users/ankus/CinePulse/scripts/dev-down.ps1) exist; `e2e-up` / `e2e-down` scripts need to be added for clean DB recreation (`docker compose down -v`), `business.holdMinutes` override support, and optional `WHATSAPP_MODE=TEST` / WireMock support.
