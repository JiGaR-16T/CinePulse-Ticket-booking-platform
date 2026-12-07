# CinePulse Release Checklist

## 1. Automated Verification Gates

- [x] Backend unit + integration suite (`.\mvnw.cmd -B clean verify`): **80 Surefire + 205 Failsafe = 285 passed**, `0` failures, `0` skipped
- [x] Frontend lint (`npm run lint`): `0` errors
- [x] Frontend TypeScript check (`npx tsc --noEmit`): `0` errors
- [x] Frontend Vitest suite (`npm run test -- --run`): **20/20 files, 82/82 tests passing**
- [x] Frontend production build (`npm run build`): succeeded cleanly
- [x] OpenAPI/DTO parity check (`npm run gen:types-check`): zero drift (`138` backend DTO/enum names, `142` TS DTO types)
- [x] Playwright E2E suite (`3` consecutive runs against real stack via `e2e-up.ps1`): **15/15 passed x 3 runs (45/45)**, `0` failures (`@hold-expiry` and `@whatsapp-test` excluded from default run per config)
- [x] Android static release verification (`npm run android:release:check`) & debug APK (`gradlew.bat assembleDebug`): passing (`BUILD SUCCESSFUL`)
- [x] Dependency audit (`npm audit --omit=dev`): `found 0 vulnerabilities`; tracked files secrets scan: `0` secret files committed

## 2. Packaging & Operations Gates

- [x] `docker compose -f infra/docker-compose.yml config --quiet` validates cleanly
- [x] Default `docker compose up` starts ONLY `postgres` and `redis`
- [x] Full-stack `docker compose --profile full up --build` (`start-demo.ps1`) serves UI + API proxy on `http://localhost:5173` (`GET / => 200`, `GET /api/v1/cities => 200`)
- [x] Clean-clone simulation in `%TEMP%\cinepulse-clean-clone` (zero pre-existing secrets) passes `start-demo.ps1` -> `200 OK`
- [x] Backup & restore round-trip (`backup-db.ps1` -> `restore-db.ps1` into `cinepulse_restore_test`) verified with matching row counts (`bookings=8, cities=8, movies=24, users=7`)

## 3. Production Profile (`SPRING_PROFILES_ACTIVE=prod`) Gates

- [x] Fresh DB applies `db/migration/common` only (`users=0`, `movies=0`, `bookings=0`, `flyway_dev=0`)
- [x] `DemoTicketBootstrapRunner` disabled (`0` mentions in prod logs)
- [x] Swagger UI & `/v3/api-docs` disabled (`401`)
- [x] `/actuator/health` hides details (`{"groups":["liveness","readiness"],"status":"UP"}`); `/actuator/env` blocked (`401`)
- [x] Fail-fast guards reject `PAYMENT_MODE=DEMO`, `WHATSAPP_LIVE_ENABLED=true`, short `JWT_SECRET`, and missing active `APP_TICKET_HMAC_KEYS`
- [x] `cookie-secure: true`, CORS restricted (`403` for disallowed origin), zero secrets in startup logs
- [x] Initial `ADMIN` bootstrap procedure documented (`fn_register_customer` + `fn_admin_change_user_role` in [PRODUCTION-NOTES.md](PRODUCTION-NOTES.md))
