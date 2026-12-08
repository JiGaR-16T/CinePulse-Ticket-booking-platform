-- Prompt #27 D4: Upgrade program schema additions (TMDB metadata, cast photos, push tokens, watchlist & preferences)
-- Additive migration; preserves all existing V1/V2 objects, constraints, triggers, and data.

ALTER TABLE movies
  ADD COLUMN IF NOT EXISTS backdrop_url TEXT,
  ADD COLUMN IF NOT EXISTS tmdb_id BIGINT,
  ADD COLUMN IF NOT EXISTS metadata_source VARCHAR(32) NOT NULL DEFAULT 'ADMIN',
  ADD COLUMN IF NOT EXISTS metadata_updated_at TIMESTAMPTZ;

CREATE UNIQUE INDEX IF NOT EXISTS idx_movies_tmdb_id
  ON movies (tmdb_id)
  WHERE tmdb_id IS NOT NULL;

ALTER TABLE movie_cast
  ADD COLUMN IF NOT EXISTS photo_url TEXT;

CREATE TABLE IF NOT EXISTS user_watchlist (
  user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  movie_id BIGINT NOT NULL REFERENCES movies(id) ON DELETE CASCADE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  PRIMARY KEY (user_id, movie_id)
);

CREATE INDEX IF NOT EXISTS idx_user_watchlist_user_created
  ON user_watchlist (user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS user_preferences (
  user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  theme_id VARCHAR(40) NOT NULL DEFAULT 'midnight-cinema',
  preferred_genres TEXT,
  preferred_languages TEXT,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS device_push_tokens (
  id BIGSERIAL PRIMARY KEY,
  user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  platform VARCHAR(16) NOT NULL CHECK (platform IN ('ANDROID', 'WEB')),
  token TEXT NOT NULL UNIQUE,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  last_seen_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_device_push_tokens_user_active
  ON device_push_tokens (user_id, is_active);

GRANT SELECT, INSERT, UPDATE, DELETE ON user_watchlist, user_preferences, device_push_tokens TO cinepulse_app;
GRANT USAGE, SELECT ON SEQUENCE device_push_tokens_id_seq TO cinepulse_app;
