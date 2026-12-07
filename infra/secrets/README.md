# CinePulse Infrastructure Secrets (Untracked)

This directory holds local development secret files consumed by `infra/docker-compose.yml` and `infra/scripts/dev-env.*`:

- `postgres_password.txt` — PostgreSQL superuser (`postgres`) password (used only for container bootstrap and `pg_isready` healthchecks)
- `migrator_password.txt` — `cinepulse_migrator` password (`FLYWAY_PASSWORD`)
- `app_password.txt` — `cinepulse_app` password (`DB_PASSWORD`)
- `role_manager_password.txt` — `cinepulse_role_manager` password (`ROLE_MANAGER_DB_PASSWORD`)
- `jwt_secret.txt` — symmetric HS256 JWT signing key (`JWT_SECRET`, min 32 bytes)
- `refresh_token_pepper.txt` — server-side pepper for hashed refresh tokens (`REFRESH_TOKEN_PEPPER`, min 32 bytes)
- `ticket_hmac_key_1.txt` — active key v1 for `APP_TICKET_HMAC_KEYS` (`APP_TICKET_ACTIVE_KEY_VERSION=1`)

## Generating Secrets

Run the helper script from the repository root:

- **Git Bash / Linux / macOS:** `./infra/scripts/create-dev-secrets.sh`
- **Windows PowerShell:** `.\infra\scripts\create-dev-secrets.ps1`

## Security Rules

1. **Never commit** any `*.txt` file in this directory (enforced by both root `.gitignore` and `infra/secrets/.gitignore`).
2. Existing secret files are never overwritten by the generator script.
3. Updating a secret file after the PostgreSQL volume is initialized does **not** change the password inside PostgreSQL; see `infra/README.md` for role password rotation steps.
