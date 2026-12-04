-- =============================================================================
-- CinePulse Baseline Schema (30 Tables, Indexes, Security-Invoker View, Grants)
-- Runs strictly as role `cinepulse_migrator`.
-- Required extensions (pg_trgm, btree_gist, pgcrypto) must be pre-installed
-- in schema `public` by superuser `postgres` in `01-init-roles.sh`.
-- =============================================================================

-- =============================================================================
-- 0. Extension Prerequisite Guard
-- =============================================================================
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'pg_trgm')
     OR NOT EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'btree_gist')
     OR NOT EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'pgcrypto') THEN
    RAISE EXCEPTION 'Required extensions (pg_trgm, btree_gist, pgcrypto) must be installed by superuser in 01-init-roles.sh prior to V1 migration';
  END IF;
END $$;

-- =============================================================================
-- 1. Default-Privilege Hardening for `cinepulse_migrator`
-- =============================================================================
ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator IN SCHEMA public REVOKE ALL ON TABLES FROM PUBLIC;
ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator IN SCHEMA public REVOKE ALL ON SEQUENCES FROM PUBLIC;
-- Function default EXECUTE is granted globally to PUBLIC in PostgreSQL; global REVOKE removes it
ALTER DEFAULT PRIVILEGES FOR ROLE cinepulse_migrator REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;

-- =============================================================================
-- 2. Core Tables (All 30 Tables in Foreign-Key-Valid Creation Order)
-- =============================================================================

-- 1. roles
CREATE TABLE roles (
  id BIGSERIAL PRIMARY KEY,
  name VARCHAR(32) NOT NULL UNIQUE,
  description VARCHAR(255)
);

-- 2. users
CREATE TABLE users (
  id BIGSERIAL PRIMARY KEY,
  role_id BIGINT NOT NULL REFERENCES roles(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  name VARCHAR(120) NOT NULL,
  email VARCHAR(255) NOT NULL UNIQUE,
  password VARCHAR(255) NOT NULL,
  phone VARCHAR(20),
  whatsapp_number VARCHAR(20),
  whatsapp_opt_in BOOLEAN NOT NULL DEFAULT FALSE,
  whatsapp_opted_in_at TIMESTAMPTZ,
  whatsapp_consent_source VARCHAR(64),
  ticket_mode VARCHAR(24) NOT NULL DEFAULT 'M_TICKET' CHECK (ticket_mode IN ('M_TICKET', 'BOX_OFFICE_PICKUP')),
  fb_preference BOOLEAN NOT NULL DEFAULT TRUE,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  authz_version BIGINT NOT NULL DEFAULT 1 CHECK (authz_version >= 1),
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CONSTRAINT chk_usr_wa_consent CHECK (
    (whatsapp_opt_in = FALSE) OR (whatsapp_number IS NOT NULL AND whatsapp_opted_in_at IS NOT NULL)
  )
);

-- 3. cities
CREATE TABLE cities (
  id BIGSERIAL PRIMARY KEY,
  name VARCHAR(100) NOT NULL,
  state VARCHAR(100) NOT NULL,
  is_popular BOOLEAN NOT NULL DEFAULT FALSE,
  CONSTRAINT uq_cities_name_state UNIQUE (name, state)
);

-- 4. genres
CREATE TABLE genres (
  id BIGSERIAL PRIMARY KEY,
  name VARCHAR(64) NOT NULL UNIQUE
);

-- 5. languages
CREATE TABLE languages (
  id BIGSERIAL PRIMARY KEY,
  code VARCHAR(16) NOT NULL UNIQUE,
  name VARCHAR(64) NOT NULL UNIQUE
);

-- 6. formats
CREATE TABLE formats (
  id BIGSERIAL PRIMARY KEY,
  code VARCHAR(24) NOT NULL UNIQUE,
  name VARCHAR(64) NOT NULL UNIQUE
);

-- 7. movies
CREATE TABLE movies (
  id BIGSERIAL PRIMARY KEY,
  title VARCHAR(255) NOT NULL,
  description TEXT,
  duration_minutes INT NOT NULL CHECK (duration_minutes > 0),
  certification VARCHAR(16) NOT NULL DEFAULT 'UA',
  rating NUMERIC(3,1) NOT NULL DEFAULT 0.0 CHECK (rating BETWEEN 0.0 AND 10.0),
  votes_count INT NOT NULL DEFAULT 0 CHECK (votes_count >= 0),
  release_date DATE NOT NULL,
  poster_url TEXT,
  trailer_url TEXT,
  is_active BOOLEAN NOT NULL DEFAULT TRUE
);

-- 8. movie_genres
CREATE TABLE movie_genres (
  movie_id BIGINT NOT NULL REFERENCES movies(id) ON DELETE CASCADE ON UPDATE CASCADE,
  genre_id BIGINT NOT NULL REFERENCES genres(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  PRIMARY KEY (movie_id, genre_id)
);

-- 9. movie_languages
CREATE TABLE movie_languages (
  movie_id BIGINT NOT NULL REFERENCES movies(id) ON DELETE CASCADE ON UPDATE CASCADE,
  language_id BIGINT NOT NULL REFERENCES languages(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  PRIMARY KEY (movie_id, language_id)
);

-- 10. movie_formats
CREATE TABLE movie_formats (
  movie_id BIGINT NOT NULL REFERENCES movies(id) ON DELETE CASCADE ON UPDATE CASCADE,
  format_id BIGINT NOT NULL REFERENCES formats(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  PRIMARY KEY (movie_id, format_id)
);

-- 11. movie_cast
CREATE TABLE movie_cast (
  id BIGSERIAL PRIMARY KEY,
  movie_id BIGINT NOT NULL REFERENCES movies(id) ON DELETE CASCADE ON UPDATE CASCADE,
  person_name VARCHAR(120) NOT NULL,
  role_type VARCHAR(24) NOT NULL CHECK (role_type IN ('ACTOR', 'DIRECTOR', 'CREW')),
  character_name VARCHAR(120),
  display_order INT NOT NULL DEFAULT 1
);

-- 12. theaters
CREATE TABLE theaters (
  id BIGSERIAL PRIMARY KEY,
  city_id BIGINT NOT NULL REFERENCES cities(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  name VARCHAR(255) NOT NULL,
  area VARCHAR(120),
  address TEXT NOT NULL,
  timezone VARCHAR(64) NOT NULL DEFAULT 'Asia/Kolkata',
  logo_url TEXT,
  allows_cancellation BOOLEAN NOT NULL DEFAULT TRUE,
  is_active BOOLEAN NOT NULL DEFAULT TRUE
);

-- 13. screens
CREATE TABLE screens (
  id BIGSERIAL PRIMARY KEY,
  theater_id BIGINT NOT NULL REFERENCES theaters(id) ON DELETE CASCADE ON UPDATE CASCADE,
  name VARCHAR(100) NOT NULL,
  total_seats INT NOT NULL DEFAULT 0 CHECK (total_seats >= 0),
  sound_type VARCHAR(64),
  CONSTRAINT uq_screens_th_name UNIQUE (theater_id, name)
);

-- 14. screen_formats
CREATE TABLE screen_formats (
  screen_id BIGINT NOT NULL REFERENCES screens(id) ON DELETE CASCADE ON UPDATE CASCADE,
  format_id BIGINT NOT NULL REFERENCES formats(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  PRIMARY KEY (screen_id, format_id)
);

-- 15. seat_categories
CREATE TABLE seat_categories (
  id BIGSERIAL PRIMARY KEY,
  name VARCHAR(32) NOT NULL UNIQUE,
  default_multiplier NUMERIC(4,2) NOT NULL DEFAULT 1.00 CHECK (default_multiplier > 0),
  display_order INT NOT NULL DEFAULT 1
);

-- 16. seats
CREATE TABLE seats (
  id BIGSERIAL PRIMARY KEY,
  screen_id BIGINT NOT NULL REFERENCES screens(id) ON DELETE CASCADE ON UPDATE CASCADE,
  seat_category_id BIGINT NOT NULL REFERENCES seat_categories(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  seat_number VARCHAR(16) NOT NULL,
  seat_row VARCHAR(8) NOT NULL,
  seat_col INT NOT NULL CHECK (seat_col > 0),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  CONSTRAINT uq_seats_num UNIQUE (screen_id, seat_number),
  CONSTRAINT uq_seats_rc UNIQUE (screen_id, seat_row, seat_col),
  CONSTRAINT uq_seats_id_screen UNIQUE (id, screen_id)
);

-- 17. shows
CREATE TABLE shows (
  id BIGSERIAL PRIMARY KEY,
  movie_id BIGINT NOT NULL REFERENCES movies(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  screen_id BIGINT NOT NULL REFERENCES screens(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  language_id BIGINT NOT NULL REFERENCES languages(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  format_id BIGINT NOT NULL REFERENCES formats(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  start_at TIMESTAMPTZ NOT NULL,
  end_at TIMESTAMPTZ NOT NULL,
  buffer_minutes INT NOT NULL DEFAULT 20 CHECK (buffer_minutes >= 0),
  cleaning_end_at TIMESTAMPTZ NOT NULL,
  base_price NUMERIC(10,2) NOT NULL CHECK (base_price >= 0),
  status VARCHAR(16) NOT NULL DEFAULT 'SCHEDULED' CHECK (status IN ('SCHEDULED', 'CANCELLED', 'COMPLETED')),
  CONSTRAINT chk_shows_times CHECK (end_at > start_at AND cleaning_end_at >= end_at),
  CONSTRAINT uq_shows_id_screen UNIQUE (id, screen_id),
  CONSTRAINT fk_sh_movie_lang FOREIGN KEY (movie_id, language_id) REFERENCES movie_languages(movie_id, language_id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT fk_sh_movie_fmt FOREIGN KEY (movie_id, format_id) REFERENCES movie_formats(movie_id, format_id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT fk_sh_screen_fmt FOREIGN KEY (screen_id, format_id) REFERENCES screen_formats(screen_id, format_id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT excl_shows_screen_no_overlap EXCLUDE USING gist (
    screen_id WITH =,
    tstzrange(start_at, cleaning_end_at, '[)') WITH &&
  ) WHERE (status <> 'CANCELLED')
);

-- 18. show_seats
CREATE TABLE show_seats (
  id BIGSERIAL PRIMARY KEY,
  show_id BIGINT NOT NULL,
  seat_id BIGINT NOT NULL,
  screen_id BIGINT NOT NULL,
  price NUMERIC(10,2) NOT NULL CHECK (price >= 0),
  status VARCHAR(16) NOT NULL DEFAULT 'AVAILABLE' CHECK (status IN ('AVAILABLE', 'HOLD', 'BOOKED')),
  held_by_user_id BIGINT REFERENCES users(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  hold_expires_at TIMESTAMPTZ,
  version BIGINT NOT NULL DEFAULT 0,
  CONSTRAINT uq_show_seats UNIQUE (show_id, seat_id),
  CONSTRAINT chk_ss_hold_fields CHECK (
    (status = 'HOLD' AND held_by_user_id IS NOT NULL AND hold_expires_at IS NOT NULL)
    OR
    (status IN ('AVAILABLE', 'BOOKED') AND held_by_user_id IS NULL AND hold_expires_at IS NULL)
  ),
  CONSTRAINT fk_ss_show_screen FOREIGN KEY (show_id, screen_id) REFERENCES shows(id, screen_id) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT fk_ss_seat_screen FOREIGN KEY (seat_id, screen_id) REFERENCES seats(id, screen_id) ON DELETE RESTRICT ON UPDATE CASCADE
);

-- 19. coupons (includes C1 correction: chk_coupons_used_le_limit)
CREATE TABLE coupons (
  id BIGSERIAL PRIMARY KEY,
  code VARCHAR(32) NOT NULL UNIQUE,
  description VARCHAR(255) NOT NULL,
  discount_type VARCHAR(16) NOT NULL CHECK (discount_type IN ('PERCENTAGE', 'FLAT')),
  discount_value NUMERIC(10,2) NOT NULL CHECK (discount_value > 0),
  max_discount NUMERIC(10,2),
  min_order_amount NUMERIC(10,2) NOT NULL DEFAULT 0.00,
  valid_from TIMESTAMPTZ NOT NULL,
  valid_until TIMESTAMPTZ NOT NULL,
  usage_limit INT NOT NULL DEFAULT 1000 CHECK (usage_limit > 0),
  used_count INT NOT NULL DEFAULT 0 CHECK (used_count >= 0),
  max_uses_per_user INT NOT NULL DEFAULT 1 CHECK (max_uses_per_user > 0),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  CONSTRAINT chk_coupons_dates CHECK (valid_until > valid_from),
  CONSTRAINT chk_coupons_used_le_limit CHECK (used_count <= usage_limit)
);

-- 20. bookings
CREATE TABLE bookings (
  id BIGSERIAL PRIMARY KEY,
  booking_reference VARCHAR(24) NOT NULL UNIQUE,
  user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  show_id BIGINT NOT NULL REFERENCES shows(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  coupon_id BIGINT REFERENCES coupons(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  ticket_subtotal NUMERIC(10,2) NOT NULL CHECK (ticket_subtotal >= 0),
  convenience_fee NUMERIC(10,2) NOT NULL DEFAULT 0.00 CHECK (convenience_fee >= 0),
  discount_amount NUMERIC(10,2) NOT NULL DEFAULT 0.00 CHECK (discount_amount >= 0),
  total_price NUMERIC(10,2) NOT NULL CHECK (total_price >= 0),
  status VARCHAR(16) NOT NULL DEFAULT 'HOLD' CHECK (status IN ('HOLD', 'CONFIRMED', 'CANCELLED', 'EXPIRED', 'FAILED')),
  idempotency_key UUID NOT NULL UNIQUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  hold_expires_at TIMESTAMPTZ,
  confirmed_at TIMESTAMPTZ,
  cancelled_at TIMESTAMPTZ,
  version BIGINT NOT NULL DEFAULT 0,
  CONSTRAINT uq_bookings_id_show UNIQUE (id, show_id),
  CONSTRAINT uq_bookings_id_user UNIQUE (id, user_id),
  CONSTRAINT chk_bk_total_math CHECK (
    convenience_fee = LEAST(ROUND(ticket_subtotal * 0.10, 2), 150.00)
    AND total_price = GREATEST(0.00, ticket_subtotal + convenience_fee - discount_amount)
  ),
  CONSTRAINT chk_bk_hold_ts CHECK ((status <> 'HOLD') OR (hold_expires_at IS NOT NULL)),
  CONSTRAINT chk_bk_confirmed_ts CHECK ((status <> 'CONFIRMED') OR (confirmed_at IS NOT NULL)),
  CONSTRAINT chk_bk_cancelled_ts CHECK ((status <> 'CANCELLED') OR (cancelled_at IS NOT NULL))
);

-- 21. booking_seats
CREATE TABLE booking_seats (
  booking_id BIGINT NOT NULL,
  show_id BIGINT NOT NULL,
  seat_id BIGINT NOT NULL,
  seat_price NUMERIC(10,2) NOT NULL CHECK (seat_price >= 0),
  seat_number_snapshot VARCHAR(16) NOT NULL,
  seat_category_snapshot VARCHAR(32) NOT NULL,
  PRIMARY KEY (booking_id, seat_id),
  CONSTRAINT fk_bs_booking_show FOREIGN KEY (booking_id, show_id) REFERENCES bookings(id, show_id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT fk_bs_show_seat FOREIGN KEY (show_id, seat_id) REFERENCES show_seats(show_id, seat_id) ON DELETE RESTRICT ON UPDATE CASCADE
);

-- 22. payments
CREATE TABLE payments (
  id BIGSERIAL PRIMARY KEY,
  booking_id BIGINT NOT NULL REFERENCES bookings(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  idempotency_key UUID NOT NULL UNIQUE,
  payment_mode VARCHAR(16) NOT NULL DEFAULT 'MOCK' CHECK (payment_mode = 'MOCK'),
  provider_code VARCHAR(32) NOT NULL DEFAULT 'MOCK_GATEWAY' CHECK (provider_code = 'MOCK_GATEWAY'),
  amount NUMERIC(10,2) NOT NULL CHECK (amount >= 0),
  payment_method VARCHAR(24) NOT NULL CHECK (payment_method IN ('UPI', 'CARD', 'NET_BANKING', 'WALLET')),
  payment_status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK (payment_status IN ('PENDING', 'SUCCESS', 'FAILED', 'CANCELLED', 'TIMED_OUT')),
  transaction_ref VARCHAR(64) NOT NULL UNIQUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  paid_at TIMESTAMPTZ,
  CONSTRAINT uq_payments_id_booking UNIQUE (id, booking_id),
  CONSTRAINT chk_pay_paid_at_strict CHECK (
    (payment_status = 'SUCCESS' AND paid_at IS NOT NULL)
    OR
    (payment_status IN ('PENDING', 'FAILED', 'CANCELLED', 'TIMED_OUT') AND paid_at IS NULL)
  )
);

-- 23. refunds
CREATE TABLE refunds (
  id BIGSERIAL PRIMARY KEY,
  payment_id BIGINT NOT NULL,
  booking_id BIGINT NOT NULL,
  refund_mode VARCHAR(16) NOT NULL DEFAULT 'MOCK' CHECK (refund_mode = 'MOCK'),
  amount NUMERIC(10,2) NOT NULL CHECK (amount > 0),
  refund_status VARCHAR(16) NOT NULL DEFAULT 'INITIATED' CHECK (refund_status IN ('INITIATED', 'PROCESSED', 'FAILED')),
  reason VARCHAR(255),
  refund_ref VARCHAR(64) NOT NULL UNIQUE,
  initiated_by_user_id BIGINT REFERENCES users(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  completed_at TIMESTAMPTZ,
  CONSTRAINT fk_ref_payment_booking FOREIGN KEY (payment_id, booking_id) REFERENCES payments(id, booking_id) ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT chk_ref_done_ts CHECK (
    (refund_status = 'PROCESSED' AND completed_at IS NOT NULL)
    OR
    (refund_status IN ('INITIATED', 'FAILED') AND completed_at IS NULL)
  )
);

-- 24. tickets
CREATE TABLE tickets (
  id BIGSERIAL PRIMARY KEY,
  booking_id BIGINT NOT NULL UNIQUE REFERENCES bookings(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  ticket_code VARCHAR(32) NOT NULL UNIQUE,
  qr_nonce VARCHAR(32) NOT NULL,
  key_version INT NOT NULL DEFAULT 1 CHECK (key_version >= 1),
  qr_token_hash CHAR(64) NOT NULL UNIQUE,
  delivery_mode VARCHAR(24) NOT NULL CHECK (delivery_mode IN ('M_TICKET', 'BOX_OFFICE_PICKUP')),
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'USED', 'VOIDED')),
  issued_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  scanned_at TIMESTAMPTZ,
  scanned_by_user_id BIGINT REFERENCES users(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  voided_at TIMESTAMPTZ,
  CONSTRAINT chk_tkt_used_ts CHECK ((status <> 'USED') OR (scanned_at IS NOT NULL)),
  CONSTRAINT chk_tkt_void_ts CHECK ((status <> 'VOIDED') OR (voided_at IS NOT NULL))
);

-- 25. coupon_usage
CREATE TABLE coupon_usage (
  id BIGSERIAL PRIMARY KEY,
  coupon_id BIGINT NOT NULL REFERENCES coupons(id) ON DELETE RESTRICT,
  user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
  booking_id BIGINT NOT NULL UNIQUE REFERENCES bookings(id) ON DELETE RESTRICT,
  discount_applied NUMERIC(10,2) NOT NULL CHECK (discount_applied >= 0),
  used_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CONSTRAINT fk_cu_booking_user FOREIGN KEY (booking_id, user_id) REFERENCES bookings(id, user_id) ON DELETE RESTRICT ON UPDATE CASCADE
);

-- 26. booking_status_history
CREATE TABLE booking_status_history (
  id BIGSERIAL PRIMARY KEY,
  booking_id BIGINT NOT NULL REFERENCES bookings(id) ON DELETE RESTRICT,
  old_status VARCHAR(20),
  new_status VARCHAR(20) NOT NULL,
  reason VARCHAR(255),
  changed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 27. reviews
CREATE TABLE reviews (
  id BIGSERIAL PRIMARY KEY,
  user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  movie_id BIGINT NOT NULL REFERENCES movies(id) ON DELETE CASCADE,
  rating SMALLINT NOT NULL CHECK (rating BETWEEN 1 AND 10),
  comment TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CONSTRAINT uq_rev_um UNIQUE (user_id, movie_id)
);

-- 28. audit_logs
CREATE TABLE audit_logs (
  id BIGSERIAL PRIMARY KEY,
  actor_user_id BIGINT REFERENCES users(id) ON DELETE RESTRICT,
  action VARCHAR(64) NOT NULL,
  entity_type VARCHAR(64) NOT NULL,
  entity_id BIGINT,
  provider_message_id VARCHAR(128),
  webhook_status VARCHAR(32),
  provider_event_at TIMESTAMPTZ,
  biz_opaque_ref VARCHAR(128),
  event_dedup_key VARCHAR(128),
  details TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 29. notifications
CREATE TABLE notifications (
  id BIGSERIAL PRIMARY KEY,
  user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  booking_id BIGINT REFERENCES bookings(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  event_type VARCHAR(32) NOT NULL CHECK (event_type IN ('BOOKING_CONFIRMED', 'BOOKING_CANCELLED', 'REFUND_PROCESSED', 'HOLD_EXPIRED')),
  channel VARCHAR(16) NOT NULL CHECK (channel IN ('IN_APP', 'WHATSAPP')),
  delivery_mode VARCHAR(16) NOT NULL DEFAULT 'MOCK' CHECK (delivery_mode IN ('MOCK', 'TEST', 'LIVE')),
  destination_masked VARCHAR(32),
  template_name VARCHAR(64),
  rendered_message TEXT NOT NULL,
  idempotency_key VARCHAR(80) NOT NULL UNIQUE,
  in_app_read BOOLEAN NOT NULL DEFAULT FALSE,
  status VARCHAR(24) NOT NULL CHECK (status IN ('PENDING', 'MOCK_GENERATED', 'QUEUED', 'SENDING', 'ACCEPTED_BY_PROVIDER', 'SENT', 'DELIVERED', 'READ', 'FAILED', 'DELIVERY_UNKNOWN', 'SKIPPED_NO_CONSENT', 'UNAVAILABLE')),
  is_auto_retry_safe BOOLEAN NOT NULL DEFAULT FALSE,
  provider_message_id VARCHAR(128),
  last_reserved_attempt_seq INT NOT NULL DEFAULT 0 CHECK (last_reserved_attempt_seq >= 0),
  retry_count INT NOT NULL DEFAULT 0 CHECK (retry_count >= 0),
  locked_by VARCHAR(64),
  locked_until TIMESTAMPTZ,
  lease_token UUID,
  next_retry_at TIMESTAMPTZ,
  failure_reason TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  sent_at TIMESTAMPTZ,
  delivered_at TIMESTAMPTZ,
  CONSTRAINT chk_notif_lease CHECK ((status <> 'SENDING') OR (locked_by IS NOT NULL AND locked_until IS NOT NULL AND lease_token IS NOT NULL)),
  CONSTRAINT chk_notif_retry_safety CHECK ((status <> 'DELIVERY_UNKNOWN') OR (is_auto_retry_safe = FALSE))
);

-- 30. notification_delivery_attempts
CREATE TABLE notification_delivery_attempts (
  id BIGSERIAL PRIMARY KEY,
  notification_id BIGINT NOT NULL REFERENCES notifications(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  attempt_number INT NOT NULL CHECK (attempt_number > 0),
  delivery_mode VARCHAR(16) NOT NULL CHECK (delivery_mode IN ('TEST', 'LIVE')),
  http_status INT,
  provider_status VARCHAR(32),
  provider_message_id VARCHAR(128),
  error_code VARCHAR(64),
  error_detail TEXT,
  attempted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CONSTRAINT uq_nda_notif_attempt UNIQUE (notification_id, attempt_number)
);

-- =============================================================================
-- 3. Indexes (Including pg_trgm GIN and Partial Unique / Filter Indexes)
-- =============================================================================
CREATE INDEX idx_movies_rel ON movies(release_date, is_active);
CREATE INDEX idx_movies_title_trgm ON movies USING gin(title gin_trgm_ops);
CREATE INDEX idx_cast_movie ON movie_cast(movie_id, display_order);
CREATE INDEX idx_theaters_city ON theaters(city_id);
CREATE INDEX idx_shows_movie_start ON shows(movie_id, start_at);
CREATE INDEX idx_shows_screen_start ON shows(screen_id, start_at);
CREATE INDEX idx_ss_show_status ON show_seats(show_id, status);
CREATE INDEX idx_ss_hold_exp ON show_seats(hold_expires_at) WHERE status = 'HOLD';
CREATE INDEX idx_bk_user_created ON bookings(user_id, created_at DESC);
CREATE INDEX idx_bk_show_status ON bookings(show_id, status);
CREATE INDEX idx_bk_status_exp ON bookings(hold_expires_at) WHERE status = 'HOLD';
CREATE INDEX idx_pay_bk ON payments(booking_id);
CREATE UNIQUE INDEX uq_one_success_payment_per_booking ON payments(booking_id) WHERE payment_status = 'SUCCESS';
CREATE INDEX idx_ref_bk ON refunds(booking_id);
CREATE UNIQUE INDEX uq_refund_active_per_payment ON refunds(payment_id) WHERE refund_status IN ('INITIATED', 'PROCESSED');
CREATE INDEX idx_bsh_bk ON booking_status_history(booking_id);
CREATE INDEX idx_al_ent ON audit_logs(entity_type, created_at DESC);
CREATE INDEX idx_al_actor ON audit_logs(actor_user_id, created_at DESC) WHERE actor_user_id IS NOT NULL;
CREATE UNIQUE INDEX uq_al_dedup_key ON audit_logs(event_dedup_key) WHERE event_dedup_key IS NOT NULL;
CREATE INDEX idx_al_wamid ON audit_logs(provider_message_id, provider_event_at) WHERE provider_message_id IS NOT NULL;
CREATE INDEX idx_al_unmatched_wa ON audit_logs(provider_message_id, COALESCE(provider_event_at, created_at) ASC, id ASC) WHERE action = 'WHATSAPP_WEBHOOK_EVENT' AND provider_message_id IS NOT NULL;
CREATE INDEX idx_notif_user_created ON notifications(user_id, created_at DESC);
CREATE INDEX idx_notif_outbox_claim ON notifications(delivery_mode, status, is_auto_retry_safe, next_retry_at) WHERE channel = 'WHATSAPP' AND status IN ('QUEUED', 'FAILED');
CREATE INDEX idx_notif_sending_lease_exp ON notifications(locked_until) WHERE status = 'SENDING';
CREATE INDEX idx_notif_provider_id ON notifications(provider_message_id) WHERE provider_message_id IS NOT NULL;
CREATE INDEX idx_nda_notif ON notification_delivery_attempts(notification_id, attempt_number);

-- =============================================================================
-- 4. Security-Invoker View
-- =============================================================================
CREATE OR REPLACE VIEW vw_city_show_schedule WITH (security_invoker = true) AS
SELECT c.id AS city_id, c.name AS city_name, c.state,
       t.id AS theater_id, t.name AS theater_name, t.timezone, t.allows_cancellation,
       sc.id AS screen_id, sc.name AS screen_name,
       m.id AS movie_id, m.title, l.code AS language_code, f.code AS format_code,
       sh.id AS show_id, sh.start_at, sh.end_at,
       (sh.start_at AT TIME ZONE t.timezone) AS local_start_at,
       sh.base_price
FROM shows sh
INNER JOIN movies m ON m.id = sh.movie_id
INNER JOIN languages l ON l.id = sh.language_id
INNER JOIN formats f ON f.id = sh.format_id
INNER JOIN screens sc ON sc.id = sh.screen_id
INNER JOIN theaters t ON t.id = sc.theater_id
INNER JOIN cities c ON c.id = t.city_id
WHERE sh.status = 'SCHEDULED' AND m.is_active = TRUE AND t.is_active = TRUE;

-- =============================================================================
-- 5. Least-Privilege Grants (5 Tiers for `cinepulse_app`, Zero Blanket Grants)
-- =============================================================================
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM PUBLIC;
REVOKE ALL ON ALL SEQUENCES IN SCHEMA public FROM PUBLIC;
REVOKE ALL ON ALL FUNCTIONS IN SCHEMA public FROM PUBLIC;

REVOKE ALL ON vw_city_show_schedule FROM PUBLIC, cinepulse_role_manager;
GRANT SELECT ON vw_city_show_schedule TO cinepulse_app;

-- Sequences: USAGE, SELECT only for BIGSERIAL tables where cinepulse_app inserts (excludes users_id_seq and roles_id_seq)
GRANT USAGE, SELECT ON SEQUENCE
  cities_id_seq, genres_id_seq, languages_id_seq, formats_id_seq, movies_id_seq,
  movie_cast_id_seq, theaters_id_seq, screens_id_seq, seat_categories_id_seq, seats_id_seq,
  shows_id_seq, show_seats_id_seq, coupons_id_seq, bookings_id_seq, payments_id_seq,
  refunds_id_seq, tickets_id_seq, coupon_usage_id_seq, booking_status_history_id_seq,
  reviews_id_seq, audit_logs_id_seq, notifications_id_seq, notification_delivery_attempts_id_seq
TO cinepulse_app;
REVOKE ALL ON SEQUENCE users_id_seq, roles_id_seq FROM PUBLIC, cinepulse_app, cinepulse_role_manager;

-- Group A (19 tables — SELECT, INSERT, UPDATE, DELETE)
GRANT SELECT, INSERT, UPDATE, DELETE ON
  cities, genres, languages, formats, movies, movie_genres, movie_languages,
  movie_formats, movie_cast, theaters, screens, screen_formats, seat_categories, seats, shows,
  coupon_usage, reviews
TO cinepulse_app;
-- K1 resolved: table-wide UPDATE on show_seats and coupons narrowed to explicit columns below
-- Gap 2 resolved: show_seats.price is frozen at show creation and excluded from cinepulse_app UPDATE privileges
GRANT SELECT, INSERT, DELETE ON show_seats TO cinepulse_app;
GRANT UPDATE (status, held_by_user_id, hold_expires_at, version) ON show_seats TO cinepulse_app;

GRANT SELECT, INSERT, DELETE ON coupons TO cinepulse_app;
GRANT UPDATE (
  code, description, discount_type, discount_value, max_discount,
  min_order_amount, valid_from, valid_until, usage_limit, used_count,
  max_uses_per_user, is_active
) ON coupons TO cinepulse_app;

-- Group B (4 tables — SELECT, INSERT, UPDATE; NO DELETE)
GRANT SELECT, INSERT, UPDATE ON bookings, payments, refunds, notifications TO cinepulse_app;

-- Group C (2 tables — NO DELETE; column-restricted UPDATE)
GRANT SELECT ON users TO cinepulse_app;
GRANT UPDATE (
  name, password, phone, whatsapp_number, whatsapp_opt_in, whatsapp_opted_in_at,
  whatsapp_consent_source, ticket_mode, fb_preference, is_active, authz_version, updated_at
) ON users TO cinepulse_app;

GRANT SELECT, INSERT ON tickets TO cinepulse_app;
GRANT UPDATE (status, scanned_at, scanned_by_user_id, voided_at) ON tickets TO cinepulse_app;

-- Group D (4 tables — Strictly append-only: SELECT, INSERT only)
GRANT SELECT, INSERT ON booking_seats, booking_status_history, audit_logs, notification_delivery_attempts TO cinepulse_app;

-- Group E (1 table — Read-only: SELECT only)
GRANT SELECT ON roles TO cinepulse_app;

-- ==== PROMPT #4 APPENDS FUNCTIONS, TRIGGERS AND FUNCTION ACLS BELOW ====

-- =============================================================================
-- 6. Trigger Functions & Triggers (6 Functions, 6 Triggers)
-- =============================================================================

-- 6.1 Reviews Rating Synchronization (INSERT, UPDATE incl. movie_id change, DELETE)
CREATE OR REPLACE FUNCTION fn_sync_movie_rating()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
BEGIN
  IF TG_OP = 'INSERT' THEN
    UPDATE movies
    SET rating = COALESCE((SELECT ROUND(AVG(rating)::numeric, 1) FROM reviews WHERE movie_id = NEW.movie_id), 0.0),
        votes_count = (SELECT COUNT(*) FROM reviews WHERE movie_id = NEW.movie_id)
    WHERE id = NEW.movie_id;
  ELSIF TG_OP = 'DELETE' THEN
    UPDATE movies
    SET rating = COALESCE((SELECT ROUND(AVG(rating)::numeric, 1) FROM reviews WHERE movie_id = OLD.movie_id), 0.0),
        votes_count = (SELECT COUNT(*) FROM reviews WHERE movie_id = OLD.movie_id)
    WHERE id = OLD.movie_id;
  ELSIF TG_OP = 'UPDATE' THEN
    IF OLD.movie_id IS DISTINCT FROM NEW.movie_id THEN
      UPDATE movies
      SET rating = COALESCE((SELECT ROUND(AVG(rating)::numeric, 1) FROM reviews WHERE movie_id = OLD.movie_id), 0.0),
          votes_count = (SELECT COUNT(*) FROM reviews WHERE movie_id = OLD.movie_id)
      WHERE id = OLD.movie_id;

      UPDATE movies
      SET rating = COALESCE((SELECT ROUND(AVG(rating)::numeric, 1) FROM reviews WHERE movie_id = NEW.movie_id), 0.0),
          votes_count = (SELECT COUNT(*) FROM reviews WHERE movie_id = NEW.movie_id)
      WHERE id = NEW.movie_id;
    ELSIF OLD.rating IS DISTINCT FROM NEW.rating THEN
      UPDATE movies
      SET rating = COALESCE((SELECT ROUND(AVG(rating)::numeric, 1) FROM reviews WHERE movie_id = NEW.movie_id), 0.0),
          votes_count = (SELECT COUNT(*) FROM reviews WHERE movie_id = NEW.movie_id)
      WHERE id = NEW.movie_id;
    END IF;
  END IF;
  RETURN NULL;
END;
$$;

CREATE TRIGGER trg_reviews_sync
AFTER INSERT OR UPDATE OR DELETE ON reviews
FOR EACH ROW EXECUTE FUNCTION fn_sync_movie_rating();

-- 6.2 Payment State Machine & Terminal Immutability
CREATE OR REPLACE FUNCTION fn_protect_successful_payment()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
  v_bk_status VARCHAR(16);
  v_bk_total  NUMERIC(10,2);
BEGIN
  IF TG_OP = 'DELETE' THEN
    IF OLD.payment_status <> 'PENDING' THEN
      RAISE EXCEPTION 'Immutability violation: settled/terminal payment % (status=%) cannot be deleted', OLD.id, OLD.payment_status;
    END IF;
    RETURN OLD;
  END IF;

  IF TG_OP = 'INSERT' THEN
    IF NEW.payment_status <> 'PENDING' OR NEW.paid_at IS NOT NULL THEN
      RAISE EXCEPTION 'State-machine violation: new payment must start as PENDING with paid_at NULL (got %, paid_at=%)', NEW.payment_status, NEW.paid_at;
    END IF;
    IF NEW.payment_mode <> 'MOCK' OR NEW.provider_code <> 'MOCK_GATEWAY' THEN
      RAISE EXCEPTION 'Security violation: only MOCK payment_mode and MOCK_GATEWAY provider_code are allowed';
    END IF;
    -- Plain SELECT relies on caller's prior global-order FOR UPDATE lock on bookings without lock inversion
    SELECT b.status, b.total_price INTO v_bk_status, v_bk_total FROM bookings b WHERE b.id = NEW.booking_id;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Payment rejected: booking % does not exist', NEW.booking_id;
    END IF;
    IF v_bk_status <> 'HOLD' THEN
      RAISE EXCEPTION 'Payment rejected: booking % has status %, expected HOLD', NEW.booking_id, v_bk_status;
    END IF;
    IF NEW.amount <> v_bk_total THEN
      RAISE EXCEPTION 'Amount mismatch: payment amount (%) must equal booking total_price (%)', NEW.amount, v_bk_total;
    END IF;
    RETURN NEW;
  END IF;

  IF TG_OP = 'UPDATE' THEN
    IF OLD.payment_status <> 'PENDING' THEN
      RAISE EXCEPTION 'State-machine/immutability violation: terminal payment % (status=%) is completely immutable and cannot be updated', OLD.id, OLD.payment_status;
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.booking_id IS DISTINCT FROM OLD.booking_id
       OR NEW.idempotency_key IS DISTINCT FROM OLD.idempotency_key
       OR NEW.payment_mode IS DISTINCT FROM OLD.payment_mode
       OR NEW.provider_code IS DISTINCT FROM OLD.provider_code
       OR NEW.amount IS DISTINCT FROM OLD.amount
       OR NEW.payment_method IS DISTINCT FROM OLD.payment_method
       OR NEW.transaction_ref IS DISTINCT FROM OLD.transaction_ref
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
      RAISE EXCEPTION 'Immutability violation: immutable payment attributes on % cannot be modified during settlement', OLD.id;
    END IF;
    IF NEW.payment_status NOT IN ('SUCCESS', 'FAILED', 'CANCELLED', 'TIMED_OUT') THEN
      RAISE EXCEPTION 'Invalid payment state transition: PENDING -> % on payment %', NEW.payment_status, OLD.id;
    END IF;
  END IF;

  RETURN NEW;
END;
$$;

CREATE TRIGGER trg_payments_protect_success
BEFORE INSERT OR UPDATE OR DELETE ON payments
FOR EACH ROW EXECUTE FUNCTION fn_protect_successful_payment();

-- 6.3 Full-Refund Invariant, INITIATED-Only INSERT & PROCESSED Immutability
CREATE OR REPLACE FUNCTION fn_enforce_full_refund_invariant()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
  v_pay_status VARCHAR(16);
  v_pay_amount NUMERIC(10,2);
BEGIN
  IF TG_OP = 'DELETE' THEN
    IF OLD.refund_status = 'PROCESSED' THEN
      RAISE EXCEPTION 'Immutability violation: PROCESSED refund % cannot be deleted', OLD.id;
    END IF;
    RETURN OLD;
  END IF;

  IF TG_OP = 'INSERT' THEN
    IF NEW.refund_status <> 'INITIATED' OR NEW.completed_at IS NOT NULL THEN
      RAISE EXCEPTION 'State-machine violation: new refund must start as INITIATED with completed_at NULL (got %)', NEW.refund_status;
    END IF;
    IF NEW.refund_mode <> 'MOCK' THEN
      RAISE EXCEPTION 'Security violation: only MOCK refund_mode is permitted';
    END IF;
  END IF;

  IF TG_OP = 'UPDATE' THEN
    IF OLD.refund_status = 'PROCESSED' THEN
      RAISE EXCEPTION 'Immutability violation: PROCESSED refund % is terminal and cannot be modified', OLD.id;
    END IF;
    IF NOT (
      (OLD.refund_status = 'INITIATED' AND NEW.refund_status IN ('PROCESSED', 'FAILED'))
      OR
      (OLD.refund_status = 'FAILED' AND NEW.refund_status = 'PROCESSED')
    ) THEN
      RAISE EXCEPTION 'Invalid refund state transition: % -> % on refund %', OLD.refund_status, NEW.refund_status, OLD.id;
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.payment_id IS DISTINCT FROM OLD.payment_id
       OR NEW.booking_id IS DISTINCT FROM OLD.booking_id
       OR NEW.refund_mode IS DISTINCT FROM OLD.refund_mode
       OR NEW.amount IS DISTINCT FROM OLD.amount
       OR NEW.refund_ref IS DISTINCT FROM OLD.refund_ref
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
      RAISE EXCEPTION 'Immutability violation: immutable attributes on refund % cannot be altered', OLD.id;
    END IF;
  END IF;

  SELECT p.payment_status, p.amount
  INTO v_pay_status, v_pay_amount
  FROM payments p
  WHERE p.id = NEW.payment_id AND p.booking_id = NEW.booking_id
  FOR SHARE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Linked payment (% for booking %) not found', NEW.payment_id, NEW.booking_id;
  END IF;
  IF v_pay_status <> 'SUCCESS' THEN
    RAISE EXCEPTION 'Refund denied: payment % has status %, expected SUCCESS', NEW.payment_id, v_pay_status;
  END IF;
  IF v_pay_amount <= 0.00 THEN
    RAISE EXCEPTION 'Refund denied: zero-amount payment % cannot produce a positive refund row', NEW.payment_id;
  END IF;
  IF NEW.amount <> v_pay_amount THEN
    RAISE EXCEPTION 'Full-refund invariant violated: refund amount (%) must equal collected payment amount (%)', NEW.amount, v_pay_amount;
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER trg_refunds_enforce_full
BEFORE INSERT OR UPDATE OR DELETE ON refunds
FOR EACH ROW EXECUTE FUNCTION fn_enforce_full_refund_invariant();

-- 6.4 Ticket Lifecycle, Confirmation Prerequisite & Identity Immutability
CREATE OR REPLACE FUNCTION fn_protect_ticket_lifecycle()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
  v_bk_status VARCHAR(16);
  v_has_paid  BOOLEAN;
BEGIN
  IF TG_OP = 'DELETE' THEN
    RAISE EXCEPTION 'Immutability violation: ticket % cannot be deleted', OLD.id;
  END IF;

  IF TG_OP = 'INSERT' THEN
    IF NEW.status <> 'ACTIVE' OR NEW.scanned_at IS NOT NULL OR NEW.scanned_by_user_id IS NOT NULL OR NEW.voided_at IS NOT NULL THEN
      RAISE EXCEPTION 'Ticket violation: new ticket must be inserted strictly as ACTIVE with null scan/void metadata';
    END IF;
    SELECT b.status INTO v_bk_status FROM bookings b WHERE b.id = NEW.booking_id;
    SELECT EXISTS(SELECT 1 FROM payments p WHERE p.booking_id = NEW.booking_id AND p.payment_status = 'SUCCESS') INTO v_has_paid;
    IF v_bk_status IS DISTINCT FROM 'CONFIRMED' OR NOT v_has_paid THEN
      RAISE EXCEPTION 'Ticket violation: booking % must be CONFIRMED with a settled SUCCESS payment before ticket issuance', NEW.booking_id;
    END IF;
    RETURN NEW;
  END IF;

  IF TG_OP = 'UPDATE' THEN
    IF OLD.status IN ('USED', 'VOIDED') THEN
      RAISE EXCEPTION 'Ticket immutability violation: terminal ticket % (status=%) cannot transition or change', OLD.id, OLD.status;
    END IF;
    IF NEW.status NOT IN ('USED', 'VOIDED') THEN
      RAISE EXCEPTION 'Invalid ticket transition: ACTIVE -> % on ticket %', NEW.status, OLD.id;
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.booking_id IS DISTINCT FROM OLD.booking_id
       OR NEW.ticket_code IS DISTINCT FROM OLD.ticket_code
       OR NEW.qr_nonce IS DISTINCT FROM OLD.qr_nonce
       OR NEW.key_version IS DISTINCT FROM OLD.key_version
       OR NEW.qr_token_hash IS DISTINCT FROM OLD.qr_token_hash
       OR NEW.delivery_mode IS DISTINCT FROM OLD.delivery_mode
       OR NEW.issued_at IS DISTINCT FROM OLD.issued_at THEN
      RAISE EXCEPTION 'Ticket immutability violation: core identity/cryptographic fields on ticket % cannot change', OLD.id;
    END IF;
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER trg_tickets_protect_lifecycle
BEFORE INSERT OR UPDATE OR DELETE ON tickets
FOR EACH ROW EXECUTE FUNCTION fn_protect_ticket_lifecycle();

-- 6.5 Booking Non-Deletion & Financial Snapshot Protection (C3: includes same-update HOLD transitions)
CREATE OR REPLACE FUNCTION fn_protect_booking_financials()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
BEGIN
  IF TG_OP = 'DELETE' THEN
    RAISE EXCEPTION 'Integrity violation: booking % cannot be physically deleted', OLD.id;
  END IF;
  IF OLD.status <> 'HOLD' OR NEW.status <> 'HOLD' THEN
    IF NEW.booking_reference IS DISTINCT FROM OLD.booking_reference
       OR NEW.user_id IS DISTINCT FROM OLD.user_id
       OR NEW.show_id IS DISTINCT FROM OLD.show_id
       OR NEW.coupon_id IS DISTINCT FROM OLD.coupon_id
       OR NEW.ticket_subtotal IS DISTINCT FROM OLD.ticket_subtotal
       OR NEW.convenience_fee IS DISTINCT FROM OLD.convenience_fee
       OR NEW.discount_amount IS DISTINCT FROM OLD.discount_amount
       OR NEW.total_price IS DISTINCT FROM OLD.total_price
       OR NEW.idempotency_key IS DISTINCT FROM OLD.idempotency_key
       OR NEW.hold_expires_at IS DISTINCT FROM OLD.hold_expires_at
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
      RAISE EXCEPTION 'Immutability violation: booking % financials and identifiers cannot change during or after leaving HOLD', OLD.id;
    END IF;
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER trg_bookings_protect_financials
BEFORE UPDATE OR DELETE ON bookings
FOR EACH ROW EXECUTE FUNCTION fn_protect_booking_financials();

-- 6.6 Users Non-Deletion, Immutable Identity & Monotonic authz_version
CREATE OR REPLACE FUNCTION fn_protect_users_immutable_and_version()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
BEGIN
  IF TG_OP = 'DELETE' THEN
    RAISE EXCEPTION 'Integrity violation: user % cannot be physically deleted', OLD.id;
  END IF;
  IF NEW.id IS DISTINCT FROM OLD.id
     OR NEW.email IS DISTINCT FROM OLD.email
     OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
    RAISE EXCEPTION 'Immutability violation: id, email, and created_at on user % cannot be modified', OLD.id;
  END IF;
  IF NEW.authz_version < OLD.authz_version THEN
    RAISE EXCEPTION 'Security invariant violation: authz_version cannot decrement (% -> %) on user %', OLD.authz_version, NEW.authz_version, OLD.id;
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER trg_users_protect_version
BEFORE UPDATE OR DELETE ON users
FOR EACH ROW EXECUTE FUNCTION fn_protect_users_immutable_and_version();

-- =============================================================================
-- 7. Callable Functions (3 Functions)
-- =============================================================================

-- 7.1 Batch Expired Hold Cleanup (SECURITY INVOKER, Global Lock Order, 5 Typed Columns)
CREATE OR REPLACE FUNCTION fn_release_expired_holds(p_batch_size INT DEFAULT 100)
RETURNS TABLE (
  booking_id BIGINT,
  show_id BIGINT,
  seat_id BIGINT,
  user_id BIGINT,
  idempotency_key UUID
)
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
BEGIN
  RETURN QUERY
  WITH candidate_ids AS (
    SELECT b0.id
    FROM public.bookings b0
    WHERE b0.status = 'HOLD'
      AND b0.hold_expires_at < NOW()
    ORDER BY b0.id ASC
    LIMIT p_batch_size
  ),
  locked_bookings AS (
    SELECT b.id, b.show_id, b.user_id, b.idempotency_key
    FROM public.bookings b
    INNER JOIN candidate_ids c ON c.id = b.id
    WHERE b.status = 'HOLD'
      AND b.hold_expires_at < NOW()
    ORDER BY b.id ASC
    FOR UPDATE OF b SKIP LOCKED
  ),
  locked_seats AS (
    SELECT ss.id AS show_seat_id, ss.show_id, ss.seat_id, lb.id AS bk_id
    FROM locked_bookings lb
    INNER JOIN public.booking_seats bs ON bs.booking_id = lb.id AND bs.show_id = lb.show_id
    INNER JOIN public.show_seats ss ON ss.show_id = bs.show_id AND ss.seat_id = bs.seat_id
    WHERE ss.status = 'HOLD'
      AND ss.held_by_user_id = lb.user_id
      AND ss.hold_expires_at <= NOW()
    ORDER BY ss.show_id ASC, ss.seat_id ASC
    FOR UPDATE OF ss
  ),
  released_seats AS (
    UPDATE public.show_seats ss
    SET status = 'AVAILABLE',
        held_by_user_id = NULL,
        hold_expires_at = NULL,
        version = ss.version + 1
    FROM locked_seats ls
    WHERE ss.id = ls.show_seat_id
    RETURNING ls.bk_id, ss.show_id, ss.seat_id
  ),
  expired_bookings AS (
    UPDATE public.bookings b
    SET status = 'EXPIRED',
        version = b.version + 1
    FROM locked_bookings lb
    WHERE b.id = lb.id
      AND b.status = 'HOLD'
    RETURNING b.id, b.user_id, b.idempotency_key
  ),
  audit_hist AS (
    INSERT INTO public.booking_status_history (booking_id, old_status, new_status, reason)
    SELECT eb.id, 'HOLD', 'EXPIRED', '10-minute seat hold TTL elapsed'
    FROM expired_bookings eb
  )
  SELECT eb.id AS booking_id,
         rs.show_id,
         rs.seat_id,
         eb.user_id,
         eb.idempotency_key
  FROM expired_bookings eb
  LEFT JOIN released_seats rs ON rs.bk_id = eb.id;
END;
$$;

-- 7.2 Security-Scoped Customer Self-Registration (SECURITY DEFINER, Owned by cinepulse_migrator)
CREATE OR REPLACE FUNCTION fn_register_customer(
  p_name VARCHAR,
  p_email VARCHAR,
  p_password_hash VARCHAR,
  p_phone VARCHAR DEFAULT NULL
)
RETURNS TABLE (
  user_id BIGINT,
  name VARCHAR(120),
  email VARCHAR(255),
  role_name VARCHAR(32),
  ticket_mode VARCHAR(24),
  created_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
  v_clean_name     VARCHAR(120);
  v_clean_email    VARCHAR(255);
  v_clean_phone    VARCHAR(20);
  v_user_role_id   BIGINT;
BEGIN
  IF p_name IS NULL OR BTRIM(p_name) = '' OR char_length(BTRIM(p_name)) < 2 THEN
    RAISE EXCEPTION 'Validation error: name must be between 2 and 120 characters';
  END IF;
  v_clean_name := BTRIM(p_name);

  IF p_email IS NULL OR BTRIM(p_email) = '' THEN
    RAISE EXCEPTION 'Validation error: email is required';
  END IF;
  v_clean_email := LOWER(BTRIM(p_email));
  IF v_clean_email !~ '^[^@\s]+@[^@\s]+\.[^@\s]+$' THEN
    RAISE EXCEPTION 'Validation error: invalid email format';
  END IF;

  IF p_password_hash IS NULL OR p_password_hash !~ '^\$2[aby]\$12\$[./A-Za-z0-9]{53}$' THEN
    RAISE EXCEPTION 'Security policy violation: valid pre-computed BCrypt cost-12 password hash required';
  END IF;

  v_clean_phone := NULLIF(BTRIM(COALESCE(p_phone, '')), '');

  SELECT id INTO v_user_role_id
  FROM public.roles r
  WHERE r.name = 'USER';

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Configuration error: canonical USER role missing from roles table';
  END IF;

  RETURN QUERY
  INSERT INTO public.users (
    role_id, name, email, password, phone,
    whatsapp_number, whatsapp_opt_in, whatsapp_opted_in_at, whatsapp_consent_source,
    ticket_mode, fb_preference, is_active, authz_version
  )
  VALUES (
    v_user_role_id, v_clean_name, v_clean_email, p_password_hash, v_clean_phone,
    NULL, FALSE, NULL, NULL,
    'M_TICKET', TRUE, TRUE, 1
  )
  RETURNING users.id, users.name, users.email, 'USER'::varchar(32), users.ticket_mode, users.created_at;
END;
$$;

-- 7.3 Security-Scoped Admin Role Reassignment (SECURITY DEFINER, Owned by cinepulse_migrator)
CREATE OR REPLACE FUNCTION fn_admin_change_user_role(
  p_actor_admin_id BIGINT,
  p_target_user_id BIGINT,
  p_new_role_name VARCHAR,
  p_reason VARCHAR DEFAULT NULL
)
RETURNS TABLE (
  updated_user_id BIGINT,
  previous_role VARCHAR(32),
  new_role VARCHAR(32),
  authz_version BIGINT,
  updated_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
  v_norm_role      VARCHAR(32);
  v_first_id       BIGINT;
  v_second_id      BIGINT;
  v_actor_role     VARCHAR(32);
  v_actor_active   BOOLEAN;
  v_old_role       VARCHAR(32);
  v_new_role_id    BIGINT;
  v_new_authz_ver  BIGINT;
  v_updated_at     TIMESTAMPTZ;
BEGIN
  IF p_actor_admin_id IS NULL OR p_target_user_id IS NULL OR p_new_role_name IS NULL THEN
    RAISE EXCEPTION 'Validation error: authenticated actor admin ID, targetUserId, and newRoleName are required';
  END IF;

  IF p_actor_admin_id = p_target_user_id THEN
    RAISE EXCEPTION 'Security policy violation: admin user % cannot modify their own role', p_actor_admin_id;
  END IF;

  v_norm_role := UPPER(BTRIM(p_new_role_name));
  IF v_norm_role NOT IN ('USER', 'ADMIN') THEN
    RAISE EXCEPTION 'Validation error: unsupported role %, expected USER or ADMIN', p_new_role_name;
  END IF;

  v_first_id  := LEAST(p_actor_admin_id, p_target_user_id);
  v_second_id := GREATEST(p_actor_admin_id, p_target_user_id);

  PERFORM 1 FROM public.users u WHERE u.id = v_first_id  FOR UPDATE;
  PERFORM 1 FROM public.users u WHERE u.id = v_second_id FOR UPDATE;

  SELECT r.name, u.is_active
  INTO v_actor_role, v_actor_active
  FROM public.users u
  INNER JOIN public.roles r ON r.id = u.role_id
  WHERE u.id = p_actor_admin_id;

  IF NOT FOUND OR v_actor_active IS DISTINCT FROM TRUE OR v_actor_role <> 'ADMIN' THEN
    RAISE EXCEPTION 'Authorization violation: actor % is not an active ADMIN', p_actor_admin_id;
  END IF;

  SELECT id INTO v_new_role_id FROM public.roles WHERE name = v_norm_role;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Reference error: role % not found in roles table', v_norm_role;
  END IF;

  SELECT r.name
  INTO v_old_role
  FROM public.users u
  INNER JOIN public.roles r ON r.id = u.role_id
  WHERE u.id = p_target_user_id;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Not found: target user % does not exist', p_target_user_id;
  END IF;

  UPDATE public.users
  SET role_id = v_new_role_id,
      authz_version = users.authz_version + 1,
      updated_at = NOW()
  WHERE id = p_target_user_id
  RETURNING users.authz_version, users.updated_at INTO v_new_authz_ver, v_updated_at;

  INSERT INTO public.audit_logs (actor_user_id, action, entity_type, entity_id, details)
  VALUES (
    p_actor_admin_id,
    'ADMIN_USER_ROLE_CHANGE',
    'USER',
    p_target_user_id,
    jsonb_build_object(
      'previousRole', v_old_role,
      'newRole', v_norm_role,
      'authzVersion', v_new_authz_ver,
      'reason', COALESCE(NULLIF(BTRIM(p_reason), ''), 'Admin portal role assignment')
    )::text
  );

  RETURN QUERY SELECT p_target_user_id, v_old_role, v_norm_role, v_new_authz_ver, v_updated_at;
END;
$$;

-- =============================================================================
-- 8. Function Privilege Matrix (Section 8.4)
-- =============================================================================
REVOKE ALL ON ALL FUNCTIONS IN SCHEMA public FROM PUBLIC;

REVOKE ALL ON FUNCTION
  fn_sync_movie_rating(),
  fn_protect_successful_payment(),
  fn_enforce_full_refund_invariant(),
  fn_protect_ticket_lifecycle(),
  fn_protect_booking_financials(),
  fn_protect_users_immutable_and_version()
FROM PUBLIC, cinepulse_app, cinepulse_role_manager;

REVOKE ALL ON FUNCTION fn_register_customer(VARCHAR, VARCHAR, VARCHAR, VARCHAR) FROM PUBLIC, cinepulse_role_manager;
GRANT EXECUTE ON FUNCTION fn_register_customer(VARCHAR, VARCHAR, VARCHAR, VARCHAR) TO cinepulse_app;

REVOKE ALL ON FUNCTION fn_release_expired_holds(INT) FROM PUBLIC, cinepulse_role_manager;
GRANT EXECUTE ON FUNCTION fn_release_expired_holds(INT) TO cinepulse_app;

REVOKE ALL ON FUNCTION fn_admin_change_user_role(BIGINT, BIGINT, VARCHAR, VARCHAR) FROM PUBLIC, cinepulse_app;
GRANT EXECUTE ON FUNCTION fn_admin_change_user_role(BIGINT, BIGINT, VARCHAR, VARCHAR) TO cinepulse_role_manager;

-- ==== PROMPT #5: SECTION 8.8 INTEGRITY RULES ====

-- =============================================================================
-- 9. Section 8.8 Lifecycle, Coupling & Coupon Integrity (7 Functions, 11 Triggers)
-- =============================================================================

-- 9.1 Booking Lifecycle & Payment-Before-Confirmation (Items 1 & 2)
CREATE OR REPLACE FUNCTION fn_enforce_booking_lifecycle()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
  v_pay_amount NUMERIC(10,2);
  v_paid_at    TIMESTAMPTZ;
BEGIN
  IF TG_OP = 'INSERT' THEN
    IF NEW.status <> 'HOLD' OR NEW.hold_expires_at IS NULL THEN
      RAISE EXCEPTION 'Booking lifecycle violation: new booking must start in HOLD with hold_expires_at set (got status=%)', NEW.status;
    END IF;
    RETURN NEW;
  END IF;

  IF TG_OP = 'UPDATE' THEN
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.user_id IS DISTINCT FROM OLD.user_id
       OR NEW.show_id IS DISTINCT FROM OLD.show_id
       OR NEW.idempotency_key IS DISTINCT FROM OLD.idempotency_key
       OR NEW.hold_expires_at IS DISTINCT FROM OLD.hold_expires_at
       OR NEW.created_at IS DISTINCT FROM OLD.created_at
       OR NEW.booking_reference IS DISTINCT FROM OLD.booking_reference THEN
      RAISE EXCEPTION 'Booking lifecycle violation: immutable booking identifier or hold_expires_at cannot change on booking %', OLD.id;
    END IF;

    IF OLD.status IN ('CANCELLED', 'EXPIRED', 'FAILED') THEN
      RAISE EXCEPTION 'Booking lifecycle violation: terminal booking % (status=%) cannot transition or change', OLD.id, OLD.status;
    END IF;

    IF NEW.status IS DISTINCT FROM OLD.status THEN
      IF NOT (
        (OLD.status = 'HOLD' AND NEW.status IN ('CONFIRMED', 'CANCELLED', 'EXPIRED', 'FAILED'))
        OR
        (OLD.status = 'CONFIRMED' AND NEW.status = 'CANCELLED')
      ) THEN
        RAISE EXCEPTION 'Booking lifecycle violation: illegal transition % -> % on booking %', OLD.status, NEW.status, OLD.id;
      END IF;
    END IF;

    IF OLD.status = 'HOLD' AND NEW.status = 'CONFIRMED' THEN
      IF NEW.confirmed_at IS NULL THEN
        RAISE EXCEPTION 'Booking lifecycle violation: CONFIRMED booking % requires confirmed_at', NEW.id;
      END IF;
      -- Compare against OLD.total_price here so same-update total_price tampering is caught
      -- cleanly by trg_bookings_protect_financials (which runs alphabetically after this trigger).
      SELECT p.amount, p.paid_at
      INTO v_pay_amount, v_paid_at
      FROM public.payments p
      WHERE p.booking_id = NEW.id
        AND p.payment_status = 'SUCCESS';

      IF NOT FOUND OR v_paid_at IS NULL OR v_pay_amount IS DISTINCT FROM OLD.total_price THEN
        RAISE EXCEPTION 'Payment-before-confirmation violation: booking % requires a settled SUCCESS payment with paid_at and amount = total_price (%)', NEW.id, OLD.total_price;
      END IF;
    END IF;

    IF NEW.status = 'CANCELLED' AND NEW.cancelled_at IS NULL THEN
      RAISE EXCEPTION 'Booking lifecycle violation: CANCELLED booking % requires cancelled_at', NEW.id;
    END IF;
  END IF;

  RETURN NEW;
END;
$$;

CREATE TRIGGER trg_bookings_enforce_lifecycle
BEFORE INSERT OR UPDATE ON bookings
FOR EACH ROW EXECUTE FUNCTION fn_enforce_booking_lifecycle();

-- 9.2 Show-Seat Lifecycle Guard (Item 4 + Addendum 5.1 INSERT/Price Protection)
CREATE OR REPLACE FUNCTION fn_enforce_show_seat_lifecycle()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
BEGIN
  IF TG_OP = 'INSERT' THEN
    IF NEW.status IS DISTINCT FROM 'AVAILABLE' THEN
      RAISE EXCEPTION 'Seat lifecycle violation: new show_seat must start as AVAILABLE (got %)', NEW.status;
    END IF;
    IF NEW.held_by_user_id IS NOT NULL OR NEW.hold_expires_at IS NOT NULL THEN
      RAISE EXCEPTION 'Seat lifecycle violation: new AVAILABLE show_seat must have null held_by_user_id and hold_expires_at';
    END IF;
    RETURN NEW;
  END IF;

  IF NEW.id IS DISTINCT FROM OLD.id
     OR NEW.show_id IS DISTINCT FROM OLD.show_id
     OR NEW.seat_id IS DISTINCT FROM OLD.seat_id
     OR NEW.screen_id IS DISTINCT FROM OLD.screen_id THEN
    RAISE EXCEPTION 'Seat lifecycle violation: immutable show_seat identifiers on % cannot change', OLD.id;
  END IF;

  IF NEW.price IS DISTINCT FROM OLD.price THEN
    RAISE EXCEPTION 'Seat lifecycle violation: frozen price on show_seat % cannot change (% -> %)', OLD.id, OLD.price, NEW.price;
  END IF;

  IF NEW.status IS DISTINCT FROM OLD.status THEN
    IF NOT (
      (OLD.status = 'AVAILABLE' AND NEW.status = 'HOLD')
      OR (OLD.status = 'HOLD' AND NEW.status IN ('BOOKED', 'AVAILABLE'))
      OR (OLD.status = 'BOOKED' AND NEW.status = 'AVAILABLE')
    ) THEN
      RAISE EXCEPTION 'Seat lifecycle violation: illegal transition % -> % on show_seat %', OLD.status, NEW.status, OLD.id;
    END IF;
  END IF;

  IF NEW.status = 'HOLD' THEN
    IF NEW.held_by_user_id IS NULL OR NEW.hold_expires_at IS NULL THEN
      RAISE EXCEPTION 'Seat lifecycle violation: HOLD show_seat % requires held_by_user_id and hold_expires_at', OLD.id;
    END IF;
  ELSE
    IF NEW.held_by_user_id IS NOT NULL OR NEW.hold_expires_at IS NOT NULL THEN
      RAISE EXCEPTION 'Seat lifecycle violation: % show_seat % must clear held_by_user_id and hold_expires_at', NEW.status, OLD.id;
    END IF;
  END IF;

  RETURN NEW;
END;
$$;

CREATE TRIGGER trg_show_seats_enforce_lifecycle
BEFORE INSERT OR UPDATE ON show_seats
FOR EACH ROW EXECUTE FUNCTION fn_enforce_show_seat_lifecycle();

-- 9.3 Deferred Cross-Table Seat <-> Booking Ownership & Coupling (Items 5, 6 & 7)
CREATE OR REPLACE FUNCTION fn_verify_seat_booking_coupling()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
  v_ss_status      VARCHAR(16);
  v_held_user_id   BIGINT;
  v_active_count   INT;
  v_active_bk_id   BIGINT;
  v_active_bk_stat VARCHAR(16);
  v_active_bk_uid  BIGINT;
  v_bk_status      VARCHAR(16);
  v_bk_uid         BIGINT;
  v_bad_seat_count INT;
  v_rec            RECORD;
BEGIN
  IF TG_TABLE_NAME = 'show_seats' THEN
    SELECT ss.status, ss.held_by_user_id
    INTO v_ss_status, v_held_user_id
    FROM public.show_seats ss
    WHERE ss.show_id = NEW.show_id
      AND ss.seat_id = NEW.seat_id;

    IF FOUND THEN
      SELECT COUNT(*)::int,
             MAX(b.id),
             MAX(b.status),
             MAX(b.user_id)
      INTO v_active_count, v_active_bk_id, v_active_bk_stat, v_active_bk_uid
      FROM public.booking_seats bs
      INNER JOIN public.bookings b ON b.id = bs.booking_id AND b.show_id = bs.show_id
      WHERE bs.show_id = NEW.show_id
        AND bs.seat_id = NEW.seat_id
        AND b.status IN ('HOLD', 'CONFIRMED');

      IF v_ss_status = 'HOLD' THEN
        IF v_active_count <> 1 OR v_active_bk_stat <> 'HOLD' OR v_active_bk_uid IS DISTINCT FROM v_held_user_id THEN
          RAISE EXCEPTION 'Seat coupling violation: HOLD show_seat (show_id=%, seat_id=%) requires exactly 1 HOLD booking owned by user % (found active_count=%, booking_status=%, booking_user=%)',
            NEW.show_id, NEW.seat_id, v_held_user_id, v_active_count, v_active_bk_stat, v_active_bk_uid;
        END IF;
      ELSIF v_ss_status = 'BOOKED' THEN
        IF v_active_count <> 1 OR v_active_bk_stat <> 'CONFIRMED' THEN
          RAISE EXCEPTION 'Seat coupling violation: BOOKED show_seat (show_id=%, seat_id=%) requires exactly 1 CONFIRMED booking (found active_count=%, booking_status=%)',
            NEW.show_id, NEW.seat_id, v_active_count, v_active_bk_stat;
        END IF;
      ELSIF v_ss_status = 'AVAILABLE' THEN
        IF v_active_count <> 0 THEN
          RAISE EXCEPTION 'Seat coupling violation: AVAILABLE show_seat (show_id=%, seat_id=%) cannot remain linked to active booking %',
            NEW.show_id, NEW.seat_id, v_active_bk_id;
        END IF;
      END IF;
    END IF;

    FOR v_rec IN
      SELECT DISTINCT b.id AS booking_id, b.status AS booking_status, b.user_id AS booking_user_id
      FROM public.booking_seats bs
      INNER JOIN public.bookings b ON b.id = bs.booking_id AND b.show_id = bs.show_id
      WHERE bs.show_id = NEW.show_id
        AND bs.seat_id = NEW.seat_id
        AND b.status IN ('HOLD', 'CONFIRMED')
    LOOP
      IF v_rec.booking_status = 'CONFIRMED' THEN
        SELECT COUNT(*)::int INTO v_bad_seat_count
        FROM public.booking_seats bs
        INNER JOIN public.show_seats ss ON ss.show_id = bs.show_id AND ss.seat_id = bs.seat_id
        WHERE bs.booking_id = v_rec.booking_id
          AND ss.status <> 'BOOKED';
        IF v_bad_seat_count > 0 THEN
          RAISE EXCEPTION 'Seat coupling violation: CONFIRMED booking % has % non-BOOKED seat(s)', v_rec.booking_id, v_bad_seat_count;
        END IF;
      ELSIF v_rec.booking_status = 'HOLD' THEN
        SELECT COUNT(*)::int INTO v_bad_seat_count
        FROM public.booking_seats bs
        INNER JOIN public.show_seats ss ON ss.show_id = bs.show_id AND ss.seat_id = bs.seat_id
        WHERE bs.booking_id = v_rec.booking_id
          AND (ss.status <> 'HOLD' OR ss.held_by_user_id IS DISTINCT FROM v_rec.booking_user_id);
        IF v_bad_seat_count > 0 THEN
          RAISE EXCEPTION 'Seat coupling violation: HOLD booking % has % seat(s) not held by user %',
            v_rec.booking_id, v_bad_seat_count, v_rec.booking_user_id;
        END IF;
      END IF;
    END LOOP;

  ELSIF TG_TABLE_NAME = 'booking_seats' THEN
    SELECT ss.status, ss.held_by_user_id
    INTO v_ss_status, v_held_user_id
    FROM public.show_seats ss
    WHERE ss.show_id = NEW.show_id
      AND ss.seat_id = NEW.seat_id;

    IF FOUND THEN
      SELECT COUNT(*)::int,
             MAX(b.id),
             MAX(b.status),
             MAX(b.user_id)
      INTO v_active_count, v_active_bk_id, v_active_bk_stat, v_active_bk_uid
      FROM public.booking_seats bs
      INNER JOIN public.bookings b ON b.id = bs.booking_id AND b.show_id = bs.show_id
      WHERE bs.show_id = NEW.show_id
        AND bs.seat_id = NEW.seat_id
        AND b.status IN ('HOLD', 'CONFIRMED');

      IF v_ss_status = 'HOLD' THEN
        IF v_active_count <> 1 OR v_active_bk_stat <> 'HOLD' OR v_active_bk_uid IS DISTINCT FROM v_held_user_id THEN
          RAISE EXCEPTION 'Seat coupling violation: HOLD show_seat (show_id=%, seat_id=%) requires exactly 1 HOLD booking owned by user % (found active_count=%, booking_status=%, booking_user=%)',
            NEW.show_id, NEW.seat_id, v_held_user_id, v_active_count, v_active_bk_stat, v_active_bk_uid;
        END IF;
      ELSIF v_ss_status = 'BOOKED' THEN
        IF v_active_count <> 1 OR v_active_bk_stat <> 'CONFIRMED' THEN
          RAISE EXCEPTION 'Seat coupling violation: BOOKED show_seat (show_id=%, seat_id=%) requires exactly 1 CONFIRMED booking (found active_count=%, booking_status=%)',
            NEW.show_id, NEW.seat_id, v_active_count, v_active_bk_stat;
        END IF;
      ELSIF v_ss_status = 'AVAILABLE' THEN
        IF v_active_count <> 0 THEN
          RAISE EXCEPTION 'Seat coupling violation: AVAILABLE show_seat (show_id=%, seat_id=%) cannot remain linked to active booking %',
            NEW.show_id, NEW.seat_id, v_active_bk_id;
        END IF;
      END IF;
    END IF;

    SELECT b.status, b.user_id
    INTO v_bk_status, v_bk_uid
    FROM public.bookings b
    WHERE b.id = NEW.booking_id;

    IF FOUND THEN
      IF v_bk_status = 'CONFIRMED' THEN
        SELECT COUNT(*)::int INTO v_bad_seat_count
        FROM public.booking_seats bs
        INNER JOIN public.show_seats ss ON ss.show_id = bs.show_id AND ss.seat_id = bs.seat_id
        WHERE bs.booking_id = NEW.booking_id
          AND ss.status <> 'BOOKED';
        IF v_bad_seat_count > 0 THEN
          RAISE EXCEPTION 'Seat coupling violation: CONFIRMED booking % has % non-BOOKED seat(s)', NEW.booking_id, v_bad_seat_count;
        END IF;
      ELSIF v_bk_status = 'HOLD' THEN
        SELECT COUNT(*)::int INTO v_bad_seat_count
        FROM public.booking_seats bs
        INNER JOIN public.show_seats ss ON ss.show_id = bs.show_id AND ss.seat_id = bs.seat_id
        WHERE bs.booking_id = NEW.booking_id
          AND (ss.status <> 'HOLD' OR ss.held_by_user_id IS DISTINCT FROM v_bk_uid);
        IF v_bad_seat_count > 0 THEN
          RAISE EXCEPTION 'Seat coupling violation: HOLD booking % has % seat(s) not held by user %', NEW.booking_id, v_bad_seat_count, v_bk_uid;
        END IF;
      ELSIF v_bk_status IN ('CANCELLED', 'EXPIRED', 'FAILED') THEN
        SELECT COUNT(*)::int INTO v_bad_seat_count
        FROM public.booking_seats bs
        INNER JOIN public.show_seats ss ON ss.show_id = bs.show_id AND ss.seat_id = bs.seat_id
        WHERE bs.booking_id = NEW.booking_id
          AND ss.status IN ('HOLD', 'BOOKED')
          AND NOT EXISTS (
            SELECT 1
            FROM public.booking_seats bs2
            INNER JOIN public.bookings b2 ON b2.id = bs2.booking_id AND b2.show_id = bs2.show_id
            WHERE bs2.show_id = bs.show_id
              AND bs2.seat_id = bs.seat_id
              AND b2.id <> NEW.booking_id
              AND b2.status IN ('HOLD', 'CONFIRMED')
          );
        IF v_bad_seat_count > 0 THEN
          RAISE EXCEPTION 'Seat coupling violation: terminal booking % (status=%) left % unowned HOLD/BOOKED seat(s)',
            NEW.booking_id, v_bk_status, v_bad_seat_count;
        END IF;
      END IF;
    END IF;

  ELSIF TG_TABLE_NAME = 'bookings' THEN
    SELECT b.status, b.user_id
    INTO v_bk_status, v_bk_uid
    FROM public.bookings b
    WHERE b.id = NEW.id;

    IF FOUND THEN
      IF v_bk_status = 'CONFIRMED' THEN
        SELECT COUNT(*)::int INTO v_bad_seat_count
        FROM public.booking_seats bs
        INNER JOIN public.show_seats ss ON ss.show_id = bs.show_id AND ss.seat_id = bs.seat_id
        WHERE bs.booking_id = NEW.id
          AND ss.status <> 'BOOKED';
        IF v_bad_seat_count > 0 THEN
          RAISE EXCEPTION 'Seat coupling violation: CONFIRMED booking % has % non-BOOKED seat(s)', NEW.id, v_bad_seat_count;
        END IF;
      ELSIF v_bk_status = 'HOLD' THEN
        SELECT COUNT(*)::int INTO v_bad_seat_count
        FROM public.booking_seats bs
        INNER JOIN public.show_seats ss ON ss.show_id = bs.show_id AND ss.seat_id = bs.seat_id
        WHERE bs.booking_id = NEW.id
          AND (ss.status <> 'HOLD' OR ss.held_by_user_id IS DISTINCT FROM v_bk_uid);
        IF v_bad_seat_count > 0 THEN
          RAISE EXCEPTION 'Seat coupling violation: HOLD booking % has % seat(s) not held by user %', NEW.id, v_bad_seat_count, v_bk_uid;
        END IF;
      ELSIF v_bk_status IN ('CANCELLED', 'EXPIRED', 'FAILED') THEN
        SELECT COUNT(*)::int INTO v_bad_seat_count
        FROM public.booking_seats bs
        INNER JOIN public.show_seats ss ON ss.show_id = bs.show_id AND ss.seat_id = bs.seat_id
        WHERE bs.booking_id = NEW.id
          AND ss.status IN ('HOLD', 'BOOKED')
          AND NOT EXISTS (
            SELECT 1
            FROM public.booking_seats bs2
            INNER JOIN public.bookings b2 ON b2.id = bs2.booking_id AND b2.show_id = bs2.show_id
            WHERE bs2.show_id = bs.show_id
              AND bs2.seat_id = bs.seat_id
              AND b2.id <> NEW.id
              AND b2.status IN ('HOLD', 'CONFIRMED')
          );
        IF v_bad_seat_count > 0 THEN
          RAISE EXCEPTION 'Seat coupling violation: terminal booking % (status=%) left % unowned HOLD/BOOKED seat(s)',
            NEW.id, v_bk_status, v_bad_seat_count;
        END IF;
      END IF;

      FOR v_rec IN
        SELECT DISTINCT bs.show_id, bs.seat_id
        FROM public.booking_seats bs
        WHERE bs.booking_id = NEW.id
      LOOP
        SELECT ss.status, ss.held_by_user_id
        INTO v_ss_status, v_held_user_id
        FROM public.show_seats ss
        WHERE ss.show_id = v_rec.show_id
          AND ss.seat_id = v_rec.seat_id;

        IF FOUND THEN
          SELECT COUNT(*)::int,
                 MAX(b.id),
                 MAX(b.status),
                 MAX(b.user_id)
          INTO v_active_count, v_active_bk_id, v_active_bk_stat, v_active_bk_uid
          FROM public.booking_seats bs
          INNER JOIN public.bookings b ON b.id = bs.booking_id AND b.show_id = bs.show_id
          WHERE bs.show_id = v_rec.show_id
            AND bs.seat_id = v_rec.seat_id
            AND b.status IN ('HOLD', 'CONFIRMED');

          IF v_ss_status = 'HOLD' THEN
            IF v_active_count <> 1 OR v_active_bk_stat <> 'HOLD' OR v_active_bk_uid IS DISTINCT FROM v_held_user_id THEN
              RAISE EXCEPTION 'Seat coupling violation: HOLD show_seat (show_id=%, seat_id=%) requires exactly 1 HOLD booking owned by user % (found active_count=%, booking_status=%, booking_user=%)',
                v_rec.show_id, v_rec.seat_id, v_held_user_id, v_active_count, v_active_bk_stat, v_active_bk_uid;
            END IF;
          ELSIF v_ss_status = 'BOOKED' THEN
            IF v_active_count <> 1 OR v_active_bk_stat <> 'CONFIRMED' THEN
              RAISE EXCEPTION 'Seat coupling violation: BOOKED show_seat (show_id=%, seat_id=%) requires exactly 1 CONFIRMED booking (found active_count=%, booking_status=%)',
                v_rec.show_id, v_rec.seat_id, v_active_count, v_active_bk_stat;
            END IF;
          ELSIF v_ss_status = 'AVAILABLE' THEN
            IF v_active_count <> 0 THEN
              RAISE EXCEPTION 'Seat coupling violation: AVAILABLE show_seat (show_id=%, seat_id=%) cannot remain linked to active booking %',
                v_rec.show_id, v_rec.seat_id, v_active_bk_id;
            END IF;
          END IF;
        END IF;
      END LOOP;
    END IF;
  END IF;

  RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_show_seats_verify_coupling
AFTER INSERT OR UPDATE ON show_seats
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION fn_verify_seat_booking_coupling();

CREATE CONSTRAINT TRIGGER trg_bookings_verify_coupling
AFTER UPDATE OF status ON bookings
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION fn_verify_seat_booking_coupling();

CREATE CONSTRAINT TRIGGER trg_booking_seats_verify_coupling
AFTER INSERT ON booking_seats
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION fn_verify_seat_booking_coupling();

-- 9.4 Global Coupon Usage Guard (Item 8 + Addendum 5.1 INSERT Guard)
CREATE OR REPLACE FUNCTION fn_protect_coupon_used_count()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
BEGIN
  IF TG_OP = 'INSERT' THEN
    IF NEW.used_count IS DISTINCT FROM 0 THEN
      RAISE EXCEPTION 'Coupon integrity violation: new coupon % must start with used_count = 0 (got %)', NEW.code, NEW.used_count;
    END IF;
    RETURN NEW;
  END IF;

  IF NEW.id IS DISTINCT FROM OLD.id THEN
    RAISE EXCEPTION 'Coupon integrity violation: coupon id cannot change';
  END IF;
  IF NEW.used_count IS DISTINCT FROM OLD.used_count THEN
    IF NEW.used_count <> OLD.used_count + 1 THEN
      RAISE EXCEPTION 'Coupon integrity violation: used_count on coupon % may only increment by +1 (% -> %)', OLD.id, OLD.used_count, NEW.used_count;
    END IF;
    IF NEW.used_count > NEW.usage_limit THEN
      RAISE EXCEPTION 'Coupon integrity violation: used_count (%) exceeds usage_limit (%) on coupon %', NEW.used_count, NEW.usage_limit, OLD.id;
    END IF;
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER trg_coupons_protect_used_count
BEFORE INSERT OR UPDATE ON coupons
FOR EACH ROW EXECUTE FUNCTION fn_protect_coupon_used_count();

-- 9.5 Per-User Coupon Limit (Item 9 — locks coupon row FOR UPDATE first)
CREATE OR REPLACE FUNCTION fn_enforce_coupon_per_user_limit()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
  v_max_per_user INT;
  v_user_count   INT;
BEGIN
  SELECT c.max_uses_per_user
  INTO v_max_per_user
  FROM public.coupons c
  WHERE c.id = NEW.coupon_id
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Coupon integrity violation: coupon % not found', NEW.coupon_id;
  END IF;

  SELECT COUNT(*)::int
  INTO v_user_count
  FROM public.coupon_usage cu
  WHERE cu.coupon_id = NEW.coupon_id
    AND cu.user_id = NEW.user_id;

  IF v_user_count > v_max_per_user THEN
    RAISE EXCEPTION 'Coupon per-user limit exceeded: user % has % uses of coupon % (max_uses_per_user=%)',
      NEW.user_id, v_user_count, NEW.coupon_id, v_max_per_user;
  END IF;

  RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_coupon_usage_enforce_per_user
AFTER INSERT ON coupon_usage
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION fn_enforce_coupon_per_user_limit();

-- 9.6 Coupon Ledger Parity: coupons.used_count == COUNT(coupon_usage) (Item 10)
CREATE OR REPLACE FUNCTION fn_verify_coupon_ledger()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
  v_coupon_id    BIGINT;
  v_used_count   INT;
  v_actual_count INT;
BEGIN
  IF TG_TABLE_NAME = 'coupons' THEN
    v_coupon_id := NEW.id;
  ELSE
    v_coupon_id := COALESCE(NEW.coupon_id, OLD.coupon_id);
  END IF;

  SELECT c.used_count
  INTO v_used_count
  FROM public.coupons c
  WHERE c.id = v_coupon_id
  FOR UPDATE;

  IF FOUND THEN
    SELECT COUNT(*)::int
    INTO v_actual_count
    FROM public.coupon_usage cu
    WHERE cu.coupon_id = v_coupon_id;

    IF v_used_count <> v_actual_count THEN
      RAISE EXCEPTION 'Coupon ledger parity violation on coupon %: used_count (%) != COUNT(coupon_usage) (%)',
        v_coupon_id, v_used_count, v_actual_count;
    END IF;
  END IF;

  RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_coupons_verify_ledger
AFTER UPDATE OF used_count ON coupons
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION fn_verify_coupon_ledger();

CREATE CONSTRAINT TRIGGER trg_coupon_usage_verify_ledger
AFTER INSERT OR DELETE ON coupon_usage
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION fn_verify_coupon_ledger();

-- 9.7 Coupon Usage <-> Booking Consistency (Item 11)
CREATE OR REPLACE FUNCTION fn_verify_coupon_usage_booking()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
  v_bk_id        BIGINT;
  v_bk_coupon_id BIGINT;
  v_bk_status    VARCHAR(16);
  v_cu_coupon_id BIGINT;
BEGIN
  IF TG_TABLE_NAME = 'coupon_usage' THEN
    v_bk_id := NEW.booking_id;
    SELECT cu.coupon_id INTO v_cu_coupon_id FROM public.coupon_usage cu WHERE cu.id = NEW.id;
    IF FOUND THEN
      SELECT b.coupon_id, b.status INTO v_bk_coupon_id, v_bk_status FROM public.bookings b WHERE b.id = v_bk_id;
      IF NOT FOUND THEN
        RAISE EXCEPTION 'Coupon usage violation: booking % not found', v_bk_id;
      END IF;
      IF v_bk_coupon_id IS DISTINCT FROM v_cu_coupon_id THEN
        RAISE EXCEPTION 'Coupon usage mismatch: coupon_usage.coupon_id (%) != bookings.coupon_id (%) on booking %',
          v_cu_coupon_id, v_bk_coupon_id, v_bk_id;
      END IF;
      IF v_bk_status NOT IN ('CONFIRMED', 'CANCELLED') THEN
        RAISE EXCEPTION 'Coupon usage violation: booking % must be CONFIRMED or CANCELLED (got %)', v_bk_id, v_bk_status;
      END IF;
    END IF;
  ELSIF TG_TABLE_NAME = 'bookings' THEN
    SELECT b.coupon_id, b.status INTO v_bk_coupon_id, v_bk_status FROM public.bookings b WHERE b.id = NEW.id;
    IF FOUND THEN
      SELECT cu.coupon_id INTO v_cu_coupon_id FROM public.coupon_usage cu WHERE cu.booking_id = NEW.id;
      IF FOUND THEN
        IF v_bk_coupon_id IS DISTINCT FROM v_cu_coupon_id THEN
          RAISE EXCEPTION 'Coupon usage mismatch: bookings.coupon_id (%) != coupon_usage.coupon_id (%) on booking %',
            v_bk_coupon_id, v_cu_coupon_id, NEW.id;
        END IF;
        IF v_bk_status NOT IN ('CONFIRMED', 'CANCELLED') THEN
          RAISE EXCEPTION 'Coupon usage violation: booking % with coupon_usage must remain CONFIRMED or CANCELLED (got %)',
            NEW.id, v_bk_status;
        END IF;
      END IF;
    END IF;
  END IF;

  RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_coupon_usage_verify_booking
AFTER INSERT OR UPDATE ON coupon_usage
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION fn_verify_coupon_usage_booking();

CREATE CONSTRAINT TRIGGER trg_bookings_verify_coupon_usage
AFTER UPDATE OF coupon_id, status ON bookings
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION fn_verify_coupon_usage_booking();

-- 9.8 Function ACL Lockdown for All New Trigger Functions (Zero EXECUTE for Any Role)
REVOKE ALL ON FUNCTION
  fn_enforce_booking_lifecycle(),
  fn_enforce_show_seat_lifecycle(),
  fn_verify_seat_booking_coupling(),
  fn_protect_coupon_used_count(),
  fn_enforce_coupon_per_user_limit(),
  fn_verify_coupon_ledger(),
  fn_verify_coupon_usage_booking()
FROM PUBLIC, cinepulse_app, cinepulse_role_manager;

