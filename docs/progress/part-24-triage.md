# CinePulse Prompt #24 Defect Triage

Baseline prior to fixes:
- Backend `.\mvnw.cmd -B clean verify`: `79` Surefire + `205` Failsafe = `284/284` passed (`0` failures, `0` skipped)
- Frontend `npm run lint`, `npx tsc --noEmit`: `0` errors
- Prompt #23 Playwright E2E: `15/15` x 3 runs + `@hold-expiry` (`1/1`) + `@whatsapp-test` (`1/1`) passed

| ID | Severity | Defect | Root Cause Confirmed | Planned Fix | Affected Files | Proof / Regression Test |
|---|---|---|---|---|---|---|
| **DEF-01** | **S3** | Unmapped API paths (`NoResourceFoundException`) return `500 INTERNAL_ERROR` instead of `404 Not Found` | **Confirmed** — `GlobalExceptionHandler` handles `HttpRequestMethodNotSupportedException` (405) and `HttpMediaTypeNotSupportedException` (415) but lacks `@ExceptionHandler(NoResourceFoundException.class)`, so Spring MVC's `NoResourceFoundException` falls through to the catch-all `Exception -> 500` handler (`SecurityRegressionIT` evidence in `task-7018.log` / `task-7028.log`). | Add `@ExceptionHandler(NoResourceFoundException.class)` returning RFC 9457 `404 Not Found` (`NOT_FOUND`). | `backend/src/main/java/com/cinepulse/common/GlobalExceptionHandler.java`, `backend/src/test/java/com/cinepulse/common/ErrorModelWebMvcTest.java` | Regression test in `ErrorModelWebMvcTest` requesting `/api/v1/nonexistent-route` (fails `500` before fix, passes `404` after fix). |
| **DEF-02** | **S4** | Minor Maven dependency patch updates available (`flyway-database-postgresql 12.11.0 -> 13.13.0`, `postgresql 42.7.14 -> 42.7.15`, `wiremock-standalone 3.13.2 -> 4.0.0-beta.44`) | **Confirmed** — `npm audit --omit=dev` has `0` vulnerabilities; `pom.xml` pins spec-mandated `Flyway 12.11.0`. | No upgrade per Prompt #24 scope discipline (pinned spec version `12.11.0`, zero vulnerabilities). | None | Documented in `docs/KNOWN-LIMITATIONS.md` |
