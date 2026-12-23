-- =============================================================================
-- CinePulse Dev Seed Update (V111 — Set All Now Showing Ticket Prices to ₹1)
-- Sets base_price and every AVAILABLE seat price to 1.00 INR for all upcoming
-- SCHEDULED shows so all Now Showing movies are priced at ₹1.
-- =============================================================================

ALTER TABLE show_seats DISABLE TRIGGER trg_show_seats_enforce_lifecycle;

UPDATE shows
SET base_price = 1.00
WHERE status = 'SCHEDULED'
  AND start_at > NOW()
  AND base_price <> 1.00;

UPDATE show_seats ss
SET price = 1.00
FROM shows sh
WHERE ss.show_id = sh.id
  AND sh.status = 'SCHEDULED'
  AND sh.start_at > NOW()
  AND ss.status = 'AVAILABLE'
  AND ss.price <> 1.00;

SET CONSTRAINTS ALL IMMEDIATE;

ALTER TABLE show_seats ENABLE TRIGGER trg_show_seats_enforce_lifecycle;
