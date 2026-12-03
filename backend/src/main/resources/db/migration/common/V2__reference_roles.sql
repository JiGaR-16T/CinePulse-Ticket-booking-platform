-- =============================================================================
-- CinePulse Reference Roles (Common Migration — Runs in All Environments)
-- Inserts ONLY canonical roles ('USER', 'ADMIN') — zero user accounts or secrets.
-- =============================================================================

INSERT INTO roles (name, description)
VALUES
  ('USER', 'Standard CinePulse customer account'),
  ('ADMIN', 'CinePulse platform administrator account')
ON CONFLICT (name) DO NOTHING;
