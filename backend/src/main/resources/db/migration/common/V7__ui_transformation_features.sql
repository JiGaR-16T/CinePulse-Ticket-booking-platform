-- Prompt #29: Complete UI/UX Transformation Backend Support
-- Tables: movie_release_reminders, support_tickets, events, event_bookings,
--         loyalty_accounts, loyalty_transactions, system_settings

CREATE TABLE IF NOT EXISTS movie_release_reminders (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    movie_id BIGINT NOT NULL REFERENCES movies(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_movie_release_reminders_user_movie UNIQUE (user_id, movie_id)
);

CREATE INDEX IF NOT EXISTS idx_movie_release_reminders_user ON movie_release_reminders(user_id);

CREATE TABLE IF NOT EXISTS support_tickets (
    id BIGSERIAL PRIMARY KEY,
    ticket_ref VARCHAR(32) NOT NULL UNIQUE,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    category VARCHAR(40) NOT NULL CHECK (category IN ('BOOKING', 'PAYMENT_DEMO', 'CANCELLATION', 'ACCOUNT', 'OTHER')),
    subject VARCHAR(160) NOT NULL,
    message TEXT NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'IN_PROGRESS', 'RESOLVED', 'CLOSED')),
    admin_reply TEXT,
    assigned_admin_id BIGINT REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_support_tickets_user ON support_tickets(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_support_tickets_status ON support_tickets(status, created_at DESC);

CREATE TABLE IF NOT EXISTS events (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(180) NOT NULL,
    category VARCHAR(40) NOT NULL CHECK (category IN ('CONCERT', 'COMEDY', 'THEATRE', 'SPORTS', 'FESTIVAL')),
    city_id BIGINT NOT NULL REFERENCES cities(id),
    venue_name VARCHAR(160) NOT NULL,
    artist_name VARCHAR(160),
    description TEXT,
    poster_url TEXT,
    event_date TIMESTAMPTZ NOT NULL,
    base_price NUMERIC(10, 2) NOT NULL CHECK (base_price >= 0),
    available_seats INT NOT NULL CHECK (available_seats >= 0),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_events_city_active ON events(city_id, is_active, event_date);

CREATE TABLE IF NOT EXISTS event_bookings (
    id BIGSERIAL PRIMARY KEY,
    booking_ref VARCHAR(32) NOT NULL UNIQUE,
    event_id BIGINT NOT NULL REFERENCES events(id),
    user_id BIGINT NOT NULL REFERENCES users(id),
    quantity INT NOT NULL CHECK (quantity BETWEEN 1 AND 10),
    total_amount NUMERIC(10, 2) NOT NULL CHECK (total_amount >= 0),
    status VARCHAR(24) NOT NULL DEFAULT 'CONFIRMED' CHECK (status IN ('CONFIRMED', 'CANCELLED')),
    payment_mode VARCHAR(24) NOT NULL DEFAULT 'MOCK',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_event_bookings_user ON event_bookings(user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS loyalty_accounts (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    points_balance INT NOT NULL DEFAULT 0 CHECK (points_balance >= 0),
    lifetime_earned INT NOT NULL DEFAULT 0 CHECK (lifetime_earned >= 0),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS loyalty_transactions (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    booking_id BIGINT REFERENCES bookings(id) ON DELETE SET NULL,
    delta_points INT NOT NULL,
    reason VARCHAR(160) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_loyalty_tx_user ON loyalty_transactions(user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS system_settings (
    setting_key VARCHAR(80) PRIMARY KEY,
    setting_value VARCHAR(240) NOT NULL,
    description VARCHAR(240) NOT NULL,
    updated_by BIGINT REFERENCES users(id) ON DELETE SET NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO system_settings (setting_key, setting_value, description) VALUES
    ('seat_lock_minutes', '10', 'Duration in minutes that selected seats remain held before expiry'),
    ('cancellation_cutoff_hours', '2', 'Hours before showtime when self-service cancellation closes'),
    ('convenience_fee_percent', '10', 'Simulated convenience fee percentage applied to ticket subtotal'),
    ('rewards_points_per_100', '5', 'Demo CinePulse Rewards points earned per ₹100 confirmed spend'),
    ('events_enabled', 'true', 'Enable Events & Live Entertainment discovery and simulated booking'),
    ('rewards_demo_enabled', 'true', 'Enable CinePulse Rewards demo loyalty programme')
ON CONFLICT (setting_key) DO NOTHING;

-- Least-privilege grants for cinepulse_app
GRANT SELECT, INSERT, DELETE ON public.movie_release_reminders TO cinepulse_app;
GRANT USAGE, SELECT ON SEQUENCE public.movie_release_reminders_id_seq TO cinepulse_app;

GRANT SELECT, INSERT, UPDATE ON public.support_tickets TO cinepulse_app;
GRANT USAGE, SELECT ON SEQUENCE public.support_tickets_id_seq TO cinepulse_app;

GRANT SELECT, INSERT, UPDATE, DELETE ON public.events TO cinepulse_app;
GRANT USAGE, SELECT ON SEQUENCE public.events_id_seq TO cinepulse_app;

GRANT SELECT, INSERT, UPDATE ON public.event_bookings TO cinepulse_app;
GRANT USAGE, SELECT ON SEQUENCE public.event_bookings_id_seq TO cinepulse_app;

GRANT SELECT, INSERT, UPDATE ON public.loyalty_accounts TO cinepulse_app;
GRANT SELECT, INSERT ON public.loyalty_transactions TO cinepulse_app;
GRANT USAGE, SELECT ON SEQUENCE public.loyalty_transactions_id_seq TO cinepulse_app;

GRANT SELECT, INSERT, UPDATE ON public.system_settings TO cinepulse_app;
