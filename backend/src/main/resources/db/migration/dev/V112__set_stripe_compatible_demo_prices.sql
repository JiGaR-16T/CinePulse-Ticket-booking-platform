-- =============================================================================
-- CinePulse Dev Seed Update (V112 — Stripe-Compatible Demo Ticket Prices)
-- V111 lowered upcoming SCHEDULED show prices to ₹1.00 INR, which is below
-- Stripe's minimum charge amount for non-INR settlement accounts ($0.50 USD,
-- ~₹45-₹50 INR after conversion). Raise upcoming AVAILABLE seat prices to
-- ₹200.00 INR base_price so test card payments clear Stripe's minimum even
-- with coupon discounts.
-- =============================================================================

ALTER TABLE show_seats DISABLE TRIGGER trg_show_seats_enforce_lifecycle;

UPDATE shows
SET base_price = 200.00
WHERE status = 'SCHEDULED'
  AND start_at > NOW()
  AND base_price < 200.00;

UPDATE show_seats ss
SET price = ROUND(sh.base_price * sc.default_multiplier, 2)
FROM shows sh
JOIN seats s ON s.screen_id = sh.screen_id
JOIN seat_categories sc ON sc.id = s.seat_category_id
WHERE ss.show_id = sh.id
  AND ss.seat_id = s.id
  AND sh.status = 'SCHEDULED'
  AND sh.start_at > NOW()
  AND ss.status = 'AVAILABLE'
  AND ss.price < 200.00;

SET CONSTRAINTS ALL IMMEDIATE;

ALTER TABLE show_seats ENABLE TRIGGER trg_show_seats_enforce_lifecycle;
