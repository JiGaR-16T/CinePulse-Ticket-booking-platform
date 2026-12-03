# CinePulse — Prompt #5 Inspection Report

## 1. Current `V1__baseline.sql` State (Before Prompt #5 Changes)

- **Tables:** 30 tables in `public` (`roles` .. `notification_delivery_attempts`).
- **View:** `vw_city_show_schedule` (`WITH (security_invoker = true)`).
- **Functions (9):** `fn_sync_movie_rating`, `fn_protect_successful_payment`, `fn_enforce_full_refund_invariant`, `fn_protect_ticket_lifecycle`, `fn_protect_booking_financials`, `fn_protect_users_immutable_and_version`, `fn_release_expired_holds`, `fn_register_customer`, `fn_admin_change_user_role`.
- **Triggers (6):** `trg_reviews_sync`, `trg_payments_protect_success`, `trg_refunds_enforce_full`, `trg_tickets_protect_lifecycle`, `trg_bookings_protect_financials`, `trg_users_protect_version`.
- **Current `cinepulse_app` Grants (`19/4/2/4/1`):**
  - `show_seats` and `coupons` currently have table-wide `SELECT, INSERT, UPDATE, DELETE` in Group A with `-- K1: UPDATE columns of show_seats and coupons are narrowed in Prompt #5`.
- **Existing Fixtures & Tests:**
  - `FixtureBuilder` creates bookings through legal state transitions (`HOLD` -> `payment PENDING` -> `payment SUCCESS` -> `booking CONFIRMED` -> `show_seats BOOKED` -> `ticket ACTIVE`).
  - *Note on Prompt #4 concurrency tests:* `HoldExpiryAndConcurrencyIT` (`test99`, `test101`, `tenThreadConcurrentSeatHoldRaceSingleWinner`) previously updated `bookings` to `CONFIRMED` without a `payments` row or updated `show_seats` to `HOLD` without creating `bookings`/`booking_seats` rows; these will be updated to full legal transactions so they pass under Section 8.8 rules.
  - *Note on `GrantMatrixIT`:* Group A checks `has_table_privilege(..., 'UPDATE')` on `show_seats` and `coupons`; once K1 replaces table-wide `UPDATE` with column-level `UPDATE`, `has_table_privilege(..., 'UPDATE')` returns `false` while `has_any_column_privilege(..., 'UPDATE')` and `has_column_privilege` on allowed columns return `true`.

## 2. Exact Column Facts from `V1__baseline.sql`

- **`bookings`:** `id`, `booking_reference`, `user_id`, `show_id`, `coupon_id`, `ticket_subtotal`, `convenience_fee`, `discount_amount`, `total_price`, `status` (`'HOLD' | 'CONFIRMED' | 'CANCELLED' | 'EXPIRED' | 'FAILED'`), `idempotency_key`, `created_at`, `hold_expires_at`, `confirmed_at`, `cancelled_at`, `version`.
- **`payments`:** `id`, `booking_id`, `idempotency_key`, `payment_mode` (`'MOCK'`), `provider_code` (`'MOCK_GATEWAY'`), `amount`, `payment_method` (`'UPI' | 'CARD' | 'NET_BANKING' | 'WALLET'`), `payment_status` (`'PENDING' | 'SUCCESS' | 'FAILED' | 'CANCELLED' | 'TIMED_OUT'`), `transaction_ref`, `created_at`, `paid_at`.
- **`show_seats`:** `id`, `show_id`, `seat_id`, `screen_id`, `price`, `status` (`'AVAILABLE' | 'HOLD' | 'BOOKED'`), `held_by_user_id`, `hold_expires_at`, `version`.
  - *Linkage to `bookings`:* `show_seats(show_id, seat_id)` links to `bookings(id, show_id)` strictly through `booking_seats(booking_id, show_id, seat_id)` via composite FKs `fk_bs_show_seat` and `fk_bs_booking_show`.
  - *No `created_at` or `is_active` column exists on `show_seats`.* Admin show-scheduling inserts `show_seats`; `fn_release_expired_holds` and optimistic locking update `version` (and `price` if adjusted).
- **`booking_seats`:** `booking_id`, `show_id`, `seat_id`, `seat_price`, `seat_number_snapshot`, `seat_category_snapshot`.
- **`coupons`:** `id`, `code`, `description`, `discount_type` (`'PERCENTAGE' | 'FLAT'`), `discount_value`, `max_discount`, `min_order_amount`, `valid_from`, `valid_until`, `usage_limit`, `used_count`, `max_uses_per_user`, `is_active`.
  - *Per-user limit column:* `max_uses_per_user` (`INT NOT NULL DEFAULT 1 CHECK (max_uses_per_user > 0)`).
  - *No `created_at` or `created_by` column exists on `coupons`.* Section 5.15 Admin Coupon Management edits `code`, `description`, `discount_type`, `discount_value`, `max_discount`, `min_order_amount`, `valid_from`, `valid_until`, `usage_limit`, `is_active` (plus `max_uses_per_user`), while payment settlement increments `used_count`.
- **`coupon_usage`:** `id`, `coupon_id`, `user_id`, `booking_id`, `discount_applied`, `used_at`.
- **`tickets`:** `id`, `booking_id`, `ticket_code`, `qr_nonce`, `key_version`, `qr_token_hash`, `delivery_mode` (`'M_TICKET' | 'BOX_OFFICE_PICKUP'`), `status` (`'ACTIVE' | 'USED' | 'VOIDED'`), `issued_at`, `scanned_at`, `scanned_by_user_id`, `voided_at`.

## 3. Coupon Usage on Confirmed Booking Cancellation (Spec Search Finding)

- Searched `research/bms_dbms.txt` for coupon behavior during booking cancellation (`Section 4.21`, `Section 5.10–5.11`, `Section 6.5`, `Section 10 #2`, `Section 13.1 #71`).
- The spec explicitly states that failed/cancelled/timed-out **payments from `HOLD`** leave `coupons.used_count` untouched, and is **silent** on restoring `coupons.used_count` or deleting `coupon_usage` when a **`CONFIRMED` booking is later cancelled**.
- Per Prompt #5 Step 1, coupon usage is **retained (no restoration)** on `CONFIRMED -> CANCELLED` (consistent with Rule 11 requiring `coupon_usage` bookings to be `CONFIRMED` or `CANCELLED`), and this is flagged as an open question for user confirmation.
