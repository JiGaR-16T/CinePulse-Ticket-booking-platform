-- =============================================================================
-- CinePulse PostgreSQL 16 Bootstrap for Neon (Pure SQL — No psql Meta-Commands)
-- =============================================================================
-- Adapted from infra/postgres/01-init-roles.sh for Neon's SQL Editor.
--
-- BEFORE RUNNING:
-- 1. Select database: cinepulse_db (create it first in the Neon console).
-- 2. Replace the three CHANGE_ME_* placeholders below with strong, UNIQUE
--    passwords (at least 16 characters each). NEVER commit real passwords.
-- 3. Store the same passwords in Vercel environment variables:
--      FLYWAY_PASSWORD          -> cinepulse_migrator
--      DB_PASSWORD              -> cinepulse_app
--      ROLE_MANAGER_DB_PASSWORD -> cinepulse_role_manager
-- =============================================================================

-- 1. Install required trusted extensions in schema public
CREATE EXTENSION IF NOT EXISTS pg_trgm SCHEMA public;
CREATE EXTENSION IF NOT EXISTS btree_gist SCHEMA public;
CREATE EXTENSION IF NOT EXISTS pgcrypto SCHEMA public;

-- 2. Create the three strictly unprivileged login roles idempotently
--    (Never overwrites passwords if a role already exists)
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'cinepulse_migrator') THEN
    EXECUTE format(
      'CREATE ROLE cinepulse_migrator WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD %L',
      'CHANGE_ME_MIGRATOR_PASSWORD_MIN_16_CHARS'
    );
  END IF;

  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'cinepulse_app') THEN
    EXECUTE format(
      'CREATE ROLE cinepulse_app WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD %L',
      'CHANGE_ME_APP_PASSWORD_MIN_16_CHARS'
    );
  END IF;

  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'cinepulse_role_manager') THEN
    EXECUTE format(
      'CREATE ROLE cinepulse_role_manager WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD %L',
      'CHANGE_ME_ROLE_MANAGER_PASSWORD_MIN_16_CHARS'
    );
  END IF;
END $$;

-- 3. Allow the current owner role (e.g., neondb_owner) to configure defaults
--    for cinepulse_migrator on managed Postgres such as Neon.
DO $$
BEGIN
  EXECUTE format('GRANT cinepulse_migrator TO %I', CURRENT_USER);
EXCEPTION
  WHEN insufficient_privilege THEN
    RAISE NOTICE 'Skipping GRANT cinepulse_migrator TO % (not permitted)', CURRENT_USER;
END $$;

-- 4. Lock down PUBLIC defaults and grant least-privilege database/schema access
REVOKE ALL ON DATABASE cinepulse_db FROM PUBLIC;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;

GRANT CONNECT ON DATABASE cinepulse_db TO cinepulse_migrator, cinepulse_app, cinepulse_role_manager;
GRANT USAGE ON SCHEMA public TO cinepulse_migrator, cinepulse_app, cinepulse_role_manager;
GRANT CREATE ON SCHEMA public TO cinepulse_migrator;

-- 5. Lock down default privileges for objects created by cinepulse_migrator
ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;
ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator IN SCHEMA public REVOKE ALL ON TABLES FROM PUBLIC;
ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator IN SCHEMA public REVOKE ALL ON SEQUENCES FROM PUBLIC;
