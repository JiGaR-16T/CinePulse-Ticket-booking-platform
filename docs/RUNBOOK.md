# CinePulse Operations Runbook

## 1. Service Architecture & Ports

| Component | Default Compose | `--profile full` Compose | Health Endpoint |
| --- | --- | --- | --- |
| PostgreSQL 16 | `127.0.0.1:5432` | `127.0.0.1:5432` (`postgres:5432` internal) | `pg_isready -U postgres -d cinepulse_db` |
| Redis 7 | `127.0.0.1:6379` | `127.0.0.1:6379` (`redis:6379` internal) | `redis-cli ping` |
| Spring Boot Backend | Run locally (`mvnw.cmd spring-boot:run`) | `127.0.0.1:8080` (`backend:8080` internal) | `GET /actuator/health` |
| React + Nginx Frontend | Vite dev (`npm run dev` on `:5173`) | `127.0.0.1:5173` (Nginx `:80`) | `GET http://localhost:5173/` |

---

## 2. Daily Lifecycle Commands

- **Start Full Demo Stack (Docker Compose `--profile full`):**
  - Windows: `.\infra\scripts\start-demo.ps1`
  - Linux/macOS: `./infra/scripts/start-demo.sh`
- **Stop Stack (preserves database & Redis volumes):**
  - Windows: `.\infra\scripts\stop-demo.ps1`
  - Linux/macOS: `./infra/scripts/stop-demo.sh`
- **Reset Demo Data (wipes volumes & re-seeds `dev` data):**
  - Windows: `.\infra\scripts\reset-demo.ps1`
  - Linux/macOS: `./infra/scripts/reset-demo.sh`
- **Inspect Logs:**
  - `docker compose -f infra/docker-compose.yml --profile full logs -f backend`
  - `docker compose -f infra/docker-compose.yml --profile full logs -f frontend`

---

## 3. PostgreSQL Backup & Restore

Backups use PostgreSQL custom format (`pg_dump -Fc`) and write to untracked `infra/backups/`.

### Create a Backup
- Windows:
  ```powershell
  .\infra\scripts\backup-db.ps1
  ```
- Linux/macOS:
  ```bash
  ./infra/scripts/backup-db.sh
  ```

### Restore a Backup
- Windows (live `cinepulse_db`):
  ```powershell
  .\infra\scripts\restore-db.ps1 -BackupFile .\infra\backups\cinepulse-cinepulse_db-YYYYMMDD-HHMMSS.dump
  ```
- Windows (verification into scratch database):
  ```powershell
  .\infra\scripts\restore-db.ps1 -BackupFile .\infra\backups\cinepulse-cinepulse_db-YYYYMMDD-HHMMSS.dump -Database cinepulse_restore_test -CreateDatabase
  ```
- Linux/macOS:
  ```bash
  ./infra/scripts/restore-db.sh ./infra/backups/cinepulse-cinepulse_db-YYYYMMDD-HHMMSS.dump cinepulse_db
  ```

---

## 4. Secret Rotation Procedures

1. **Database Role Passwords (`app_password`, `migrator_password`, `role_manager_password`):**
   - Generate new 32-byte random strings, execute `ALTER ROLE cinepulse_app WITH PASSWORD '...';` (and likewise for `cinepulse_migrator`, `cinepulse_role_manager`), update the secret store, and restart `backend`.
2. **JWT Signing Secret (`JWT_SECRET`, >= 32 bytes):**
   - Rotating `JWT_SECRET` invalidates existing 15-minute access tokens immediately; clients seamlessly re-authenticate via `/api/v1/auth/refresh` (or `/api/v1/mobile/auth/refresh`).
3. **Refresh Token Pepper (`REFRESH_TOKEN_PEPPER`, >= 32 bytes):**
   - Rotating `REFRESH_TOKEN_PEPPER` invalidates stored refresh token hashes; all active sessions will be required to log in again. Schedule during a maintenance window.
4. **Ticket QR HMAC Keys (`APP_TICKET_HMAC_KEYS` & `APP_TICKET_ACTIVE_KEY_VERSION`) — Zero-Downtime Rotation:**
   - **Step A:** Add the new key version alongside the existing version while keeping `APP_TICKET_ACTIVE_KEY_VERSION=1` initially or switching directly to `2`:
     `APP_TICKET_HMAC_KEYS={"1":"<old-secret>","2":"<new-secret>"}` and `APP_TICKET_ACTIVE_KEY_VERSION=2`.
   - **Step B:** Restart `backend`. Newly issued tickets are signed with version `2`; previously issued tickets signed with version `1` continue to verify cleanly via `v=1` in the QR payload.
   - **Step C:** After all version-`1` shows have concluded, remove `"1"` from `APP_TICKET_HMAC_KEYS` and restart `backend`.

---

## 5. Incident Recovery Playbooks

- **Show Cancellation Partial Failure:**
  - In **Admin -> Shows**, re-trigger cancellation or check **Admin -> Refunds** for `FAILED` refund rows and click **Retry** (idempotent per booking/refund).
- **WhatsApp Delivery Failures (`DELIVERY_UNKNOWN` / `FAILED`):**
  - Open **Admin -> Notifications**. Inspect failure reasons and **Retry** failed dispatches. Remember `DELIVERY_UNKNOWN` warns of potential duplicate delivery before manual retry.
- **Database Migration Lock / Flyway Failure:**
  - Check `docker compose -f infra/docker-compose.yml logs backend` and inspect `flyway_schema_history`. Never manually edit applied migration rows in production.
