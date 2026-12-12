-- Immersive Booking Experience Schema Additions (V4)
-- Additive migration preserving all V1/V2/V3 tables, triggers, constraints, and grants.

ALTER TABLE movies
  ADD COLUMN IF NOT EXISTS poster_accent_hex VARCHAR(16),
  ADD COLUMN IF NOT EXISTS poster_glow_hex VARCHAR(16);

ALTER TABLE shows
  ADD COLUMN IF NOT EXISTS interval_offset_minutes INT NOT NULL DEFAULT 60 CHECK (interval_offset_minutes >= 10),
  ADD COLUMN IF NOT EXISTS food_cutoff_minutes INT NOT NULL DEFAULT 15 CHECK (food_cutoff_minutes >= 0),
  ADD COLUMN IF NOT EXISTS interval_delivery_fee NUMERIC(10,2) NOT NULL DEFAULT 25.00 CHECK (interval_delivery_fee >= 0);

ALTER TABLE user_preferences
  ADD COLUMN IF NOT EXISTS ambient_glow_enabled BOOLEAN NOT NULL DEFAULT TRUE;

CREATE TABLE IF NOT EXISTS food_categories (
  id BIGSERIAL PRIMARY KEY,
  name VARCHAR(64) NOT NULL UNIQUE,
  display_order INT NOT NULL DEFAULT 1,
  is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE IF NOT EXISTS food_items (
  id BIGSERIAL PRIMARY KEY,
  category_id BIGINT NOT NULL REFERENCES food_categories(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  name VARCHAR(120) NOT NULL UNIQUE,
  description TEXT,
  portion_label VARCHAR(80),
  price NUMERIC(10,2) NOT NULL CHECK (price >= 0),
  image_url TEXT,
  is_veg BOOLEAN NOT NULL DEFAULT TRUE,
  is_available BOOLEAN NOT NULL DEFAULT TRUE,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  max_qty_per_order INT NOT NULL DEFAULT 10 CHECK (max_qty_per_order > 0)
);

CREATE TABLE IF NOT EXISTS food_combos (
  id BIGSERIAL PRIMARY KEY,
  category_id BIGINT NOT NULL REFERENCES food_categories(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  name VARCHAR(120) NOT NULL UNIQUE,
  description TEXT,
  price NUMERIC(10,2) NOT NULL CHECK (price >= 0),
  image_url TEXT,
  is_veg BOOLEAN NOT NULL DEFAULT TRUE,
  is_available BOOLEAN NOT NULL DEFAULT TRUE,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  max_qty_per_order INT NOT NULL DEFAULT 10 CHECK (max_qty_per_order > 0)
);

CREATE TABLE IF NOT EXISTS food_combo_items (
  combo_id BIGINT NOT NULL REFERENCES food_combos(id) ON DELETE CASCADE ON UPDATE CASCADE,
  food_item_id BIGINT NOT NULL REFERENCES food_items(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  quantity INT NOT NULL DEFAULT 1 CHECK (quantity > 0),
  PRIMARY KEY (combo_id, food_item_id)
);

CREATE TABLE IF NOT EXISTS booking_food_orders (
  id BIGSERIAL PRIMARY KEY,
  booking_id BIGINT NOT NULL UNIQUE REFERENCES bookings(id) ON DELETE CASCADE ON UPDATE CASCADE,
  order_type VARCHAR(32) NOT NULL DEFAULT 'PICKUP' CHECK (order_type IN ('PICKUP', 'INTERVAL_SEAT_DELIVERY')),
  delivery_seat_id BIGINT REFERENCES seats(id) ON DELETE SET NULL ON UPDATE CASCADE,
  delivery_seat_label VARCHAR(32),
  food_subtotal NUMERIC(10,2) NOT NULL DEFAULT 0.00 CHECK (food_subtotal >= 0),
  delivery_fee NUMERIC(10,2) NOT NULL DEFAULT 0.00 CHECK (delivery_fee >= 0),
  food_total NUMERIC(10,2) NOT NULL DEFAULT 0.00 CHECK (food_total >= 0),
  status VARCHAR(32) NOT NULL DEFAULT 'PENDING_PAYMENT' CHECK (
    status IN ('PENDING_PAYMENT', 'ORDER_RECEIVED', 'PREPARING', 'OUT_FOR_DELIVERY', 'DELIVERED', 'CANCELLED', 'FAILED')
  ),
  scheduled_delivery_at TIMESTAMPTZ,
  refunded_amount NUMERIC(10,2) NOT NULL DEFAULT 0.00 CHECK (refunded_amount >= 0),
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_booking_food_orders_status
  ON booking_food_orders (status, scheduled_delivery_at);

CREATE TABLE IF NOT EXISTS booking_food_order_items (
  id BIGSERIAL PRIMARY KEY,
  food_order_id BIGINT NOT NULL REFERENCES booking_food_orders(id) ON DELETE CASCADE ON UPDATE CASCADE,
  food_item_id BIGINT REFERENCES food_items(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  food_combo_id BIGINT REFERENCES food_combos(id) ON DELETE RESTRICT ON UPDATE CASCADE,
  item_name_snapshot VARCHAR(120) NOT NULL,
  unit_price_snapshot NUMERIC(10,2) NOT NULL CHECK (unit_price_snapshot >= 0),
  quantity INT NOT NULL CHECK (quantity > 0),
  line_total NUMERIC(10,2) NOT NULL CHECK (line_total >= 0),
  CONSTRAINT chk_bfoi_ref CHECK (
    (food_item_id IS NOT NULL AND food_combo_id IS NULL)
    OR
    (food_item_id IS NULL AND food_combo_id IS NOT NULL)
  )
);

CREATE TABLE IF NOT EXISTS food_order_status_history (
  id BIGSERIAL PRIMARY KEY,
  food_order_id BIGINT NOT NULL REFERENCES booking_food_orders(id) ON DELETE CASCADE ON UPDATE CASCADE,
  old_status VARCHAR(32),
  new_status VARCHAR(32) NOT NULL,
  updated_by_user_id BIGINT REFERENCES users(id) ON DELETE SET NULL ON UPDATE CASCADE,
  note TEXT,
  changed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_food_order_history_order_time
  ON food_order_status_history (food_order_id, changed_at ASC);

GRANT SELECT, INSERT, UPDATE, DELETE ON
  food_categories,
  food_items,
  food_combos,
  food_combo_items,
  booking_food_orders,
  booking_food_order_items,
  food_order_status_history
TO cinepulse_app;

GRANT USAGE, SELECT ON SEQUENCE
  food_categories_id_seq,
  food_items_id_seq,
  food_combos_id_seq,
  booking_food_orders_id_seq,
  booking_food_order_items_id_seq,
  food_order_status_history_id_seq
TO cinepulse_app;
