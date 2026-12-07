# CinePulse Prompt #24 Defect Fixes

## DEF-01 (S3) — Unmapped API paths return `500 INTERNAL_ERROR` instead of `404 Not Found`

- **Root Cause:** `GlobalExceptionHandler` handled `HttpRequestMethodNotSupportedException` (`405`) and `HttpMediaTypeNotSupportedException` (`415`), but lacked an `@ExceptionHandler(NoResourceFoundException.class)` handler, causing Spring MVC's `NoResourceFoundException` to fall through to the generic `Exception` handler (`500 INTERNAL_ERROR`).
- **Change Summary:** Added `@ExceptionHandler(NoResourceFoundException.class)` in `GlobalExceptionHandler` returning RFC 9457 `ProblemDetail` (`404 Not Found`, `code: "NOT_FOUND"`).
- **Files Modified:**
  - `backend/src/main/java/com/cinepulse/common/GlobalExceptionHandler.java`
  - `backend/src/test/java/com/cinepulse/common/ErrorModelWebMvcTest.java`
- **Regression Test:** `ErrorModelWebMvcTest.unmappedRouteReturns404NotFoundProblemDetail`
  - **Before Fix (`task-7246`):** `FAILED` (`Status expected:<404> but was:<500>`).
  - **After Fix (`task-7251`):** `PASSED` (`6/6` tests in `ErrorModelWebMvcTest`).
