# CinePulse Local Infrastructure

Local Docker Compose stack for **PostgreSQL 16** (`postgres:16-alpine`) and **Redis 7** (`redis:7-alpine`), bound strictly to `127.0.0.1`.

## 1. Create Local Dev Secrets

Generate the four untracked secret files in `infra/secrets/` (never overwrites existing files, never prints secret values):

- **Git Bash / Linux / macOS:**
  ```bash
  ./infra/scripts/create-dev-secrets.sh
  ```
- **Windows PowerShell:**
  ```powershell
  .\infra\scripts\create-dev-secrets.ps1
  ```

## 2. Start & Verify Infrastructure

- **Start:**
  ```bash
  docker compose -f infra/docker-compose.yml up -d --wait
  ```
- **Full Clean Verification (checks a–j):**
  - **Git Bash / Linux / macOS:** `./infra/scripts/verify-infra.sh`
  - **Windows PowerShell:** `.\infra\scripts\verify-infra.ps1`

## 3. Reset to Clean State

To wipe PostgreSQL and Redis volumes and re-run `01-init-roles.sh` from scratch:

```bash
docker compose -f infra/docker-compose.yml down -v
docker compose -f infra/docker-compose.yml up -d --wait
```

## 4. Secret Rotation Caveat (Existing Volumes)

- `01-init-roles.sh` runs **only** when the `cinepulse_pgdata` volume is empty on first boot and never alters existing role passwords.
- **Changing files in `infra/secrets/` alone does NOT update role passwords inside an already-initialized PostgreSQL volume.**
- Mismatched passwords between `infra/secrets/` (or `.env` variables `FLYWAY_PASSWORD`, `DB_PASSWORD`, `ROLE_MANAGER_DB_PASSWORD`) and PostgreSQL will cause Flyway / Spring Boot DataSource startup to **fail fast**.
- To rotate passwords on an existing volume, update the secret file AND run `ALTER ROLE <role> WITH PASSWORD '<new-secret>';` as `postgres` (with `password_encryption = 'scram-sha-256'`), or wipe the volume with `docker compose -f infra/docker-compose.yml down -v` and recreate it.

## 5. Redis Configuration

- Runs `redis:7-alpine` with `--maxmemory 256mb --maxmemory-policy noeviction` and persistent `/data` volume (`cinepulse_redisdata`) so refresh-token hashes survive restarts and seat-lock / token keys are never silently evicted.
