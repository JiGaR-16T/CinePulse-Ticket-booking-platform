# CinePulse Production Profile Notes

This document summarizes the verified `SPRING_PROFILES_ACTIVE=prod` configuration, fail-fast startup guards, operational security requirements, and first-administrator bootstrapping procedure.

---

## 1. Verified `prod` Profile Behavior

Verified against a clean PostgreSQL 16 + Redis 7 instance (`infra/docker-compose.yml`) with `SPRING_PROFILES_ACTIVE=prod`:

1. **Zero Demo / Seed Data (`db/migration/common` only):**
   - `application-prod.yml` configures `spring.flyway.locations: classpath:db/migration/common`.
   - On a fresh database, `users = 0`, `movies = 0`, `bookings = 0`, and zero `dev` seed scripts appear in `flyway_schema_history`.
   - `DemoTicketBootstrapRunner` is scoped to `@Profile("dev")` and does not run in `prod`.
2. **Swagger / OpenAPI & Actuator Lockdowns:**
   - `springdoc.api-docs.enabled: false` and `springdoc.swagger-ui.enabled: false` (`/swagger-ui/index.html` and `/v3/api-docs` are not exposed; unauthenticated requests return `401`).
   - `management.endpoint.health.show-details: when_authorized` — `/actuator/health` returns `200` with `{"groups":["liveness","readiness"],"status":"UP"}` only; `/actuator/env` is blocked (`401`).
3. **Cookies, CORS & Log Hygiene:**
   - `cinepulse.security.cookie-secure: true` sets the `Secure` attribute on web refresh cookies (requires HTTPS termination in front of Nginx/backend).
   - `CORS_ALLOWED_ORIGINS` strictly enforces configured origins (disallowed origins such as `http://localhost:5173` receive `403 Forbidden` with no `Access-Control-Allow-Origin` header when `CORS_ALLOWED_ORIGINS=https://cinepulse.example.com`).
   - Startup logs were verified to contain zero database passwords, JWT secrets, refresh peppers, or HMAC keys.
4. **Fail-Fast Startup Guards (`failFastModeValidator`):**
   - `PAYMENT_MODE=DEMO` -> refused at startup (`Unsupported PAYMENT_MODE configured (only 'MOCK' is permitted; got 'DEMO')`).
   - `WHATSAPP_LIVE_ENABLED=true` -> refused at startup (`WHATSAPP_LIVE_ENABLED=true is permanently prohibited`).
   - `JWT_SECRET` shorter than 32 bytes -> refused at startup (`JWT_SECRET must be configured with at least 32 bytes`).
   - Missing active key version in `APP_TICKET_HMAC_KEYS` -> refused at startup (`APP_TICKET_HMAC_KEYS must define a secret for active key version ...`).

---

## 2. Infrastructure & Secret Management Requirements

- **TLS Termination:** Terminate TLS 1.2+ at a reverse proxy / load balancer (ALB, Cloudflare, Caddy, or Nginx with valid certificates) forwarding `X-Forwarded-Proto: https` and `X-Forwarded-For`. Do not expose plain HTTP (`80`/`8080`) directly on the public internet because `cookie-secure: true` requires HTTPS for web refresh cookies.
- **Secret Manager:** Supply `DB_PASSWORD`, `FLYWAY_PASSWORD`, `ROLE_MANAGER_DB_PASSWORD`, `JWT_SECRET`, `REFRESH_TOKEN_PEPPER`, and `APP_TICKET_HMAC_KEYS` via your platform secret manager (AWS Secrets Manager, GCP Secret Manager, HashiCorp Vault, or Docker/Kubernetes Secrets). Never bake secrets into Docker images or commit `.env` / `infra/secrets/*` files.
- **Database Roles:** Keep the three least-privilege PostgreSQL roles separated:
  - `cinepulse_migrator` — Flyway DDL owner (`FLYWAY_USER` / `FLYWAY_PASSWORD`).
  - `cinepulse_app` — runtime CRUD role (`DB_USER` / `DB_PASSWORD`), without `ROLE` management privileges.
  - `cinepulse_role_manager` — secondary DataSource used exclusively for `fn_admin_change_user_role`.
- **Payments & WhatsApp:**
  - `PAYMENT_MODE` must remain `MOCK` (live payment gateway adapters are out of scope for this release).
  - `WHATSAPP_LIVE_ENABLED` must remain `false`. Only `MOCK` or sandbox `TEST` (`WHATSAPP_MODE=TEST`, `WHATSAPP_TEST_ENABLED=true`, Meta 5-recipient sandbox allowlist) is supported.

---

## 3. Creating the First `ADMIN` Account in Production

Because `prod` has zero seeded users and public `/api/v1/auth/register` always creates `USER` accounts, create the first `ADMIN` via the sanctioned database functions:

1. Register the initial user account via `POST /api/v1/auth/register` (or `fn_register_customer` inside `psql`) so password hashing, role assignment (`USER`), and audit invariants are preserved.
2. Connect to PostgreSQL as the privileged role-manager / bootstrap operator and promote that user to `ADMIN` using `fn_admin_change_user_role`:

```sql
-- 1. Inspect the registered user's UUID
SELECT id, email, status FROM users WHERE email = 'ops-admin@your-domain.com';

-- 2. Promote the user to ADMIN (actor_id = target_user_id for initial bootstrap)
SELECT fn_admin_change_user_role(
  p_actor_user_id => '<USER_UUID>'::uuid,
  p_target_user_id => '<USER_UUID>'::uuid,
  p_new_role_name => 'ADMIN'
);
```

3. Log in at `/admin/login` using the promoted account's credentials and immediately manage subsequent staff/admin promotions from the **Admin -> Users** UI.
