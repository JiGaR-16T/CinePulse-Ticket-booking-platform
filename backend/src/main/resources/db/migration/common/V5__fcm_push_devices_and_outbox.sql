-- Master Prompt (FCM Push Notifications): Extend device_push_tokens with device_identifier/updated_at
-- and add transactional push_notification_outbox with (booking_id, notification_type) idempotency.

ALTER TABLE device_push_tokens
  ADD COLUMN IF NOT EXISTS device_identifier VARCHAR(128),
  ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW();

CREATE TABLE IF NOT EXISTS push_notification_outbox (
  id BIGSERIAL PRIMARY KEY,
  user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  booking_id BIGINT NOT NULL REFERENCES bookings(id) ON DELETE CASCADE,
  notification_type VARCHAR(64) NOT NULL,
  title VARCHAR(200) NOT NULL,
  body TEXT NOT NULL,
  movie_name VARCHAR(255),
  theatre_name VARCHAR(255),
  booking_reference VARCHAR(64),
  target_route VARCHAR(255) NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'SENT', 'PARTIAL', 'FAILED')),
  attempt_count INTEGER NOT NULL DEFAULT 0,
  last_error TEXT,
  next_retry_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  sent_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CONSTRAINT uq_push_outbox_booking_type UNIQUE (booking_id, notification_type)
);

CREATE INDEX IF NOT EXISTS idx_push_outbox_status_retry
  ON push_notification_outbox (status, next_retry_at)
  WHERE status IN ('PENDING', 'PARTIAL');

GRANT SELECT, INSERT, UPDATE, DELETE ON push_notification_outbox TO cinepulse_app;
GRANT USAGE, SELECT ON SEQUENCE push_notification_outbox_id_seq TO cinepulse_app;
