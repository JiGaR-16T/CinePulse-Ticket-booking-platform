# Prompt #16 Inspection Report — Dev Seed Architecture, Schema & Invariants

**Date:** 2026-12-06  
**Host OS & Shell:** `Windows_NT` / Windows PowerShell 5.1 (`mvnw.cmd` used for Maven Wrapper; `clean verify` clean prior baseline: `77/77` Surefire + `191/191` Failsafe = `268/268`, frontend lint/test/build clean).  

---

## 1. Environment Configuration & Migration Layout

| File | `spring.flyway.locations` | Security / Profile Notes |
|---|---|---|
| `backend/src/main/resources/application.yml` | `${SPRING_FLYWAY_LOCATIONS:classpath:db/migration/common}` | Production-safe default excludes `db/migration/dev` |
| `backend/src/main/resources/application-dev.yml` | `[classpath:db/migration/common, classpath:db/migration/dev]` | `cookie-secure: false`, Swagger enabled, health details `always` |
| `backend/src/main/resources/application-prod.yml` | `[classpath:db/migration/common]` | `cookie-secure: true`, Swagger disabled, health details `when_authorized` |
| `backend/src/main/resources/db/migration/common/` | `V1__baseline.sql`, `V2__reference_roles.sql` | Baseline schema/triggers/grants + canonical `USER`/`ADMIN` roles only |
| `backend/src/main/resources/db/migration/dev/` | Currently `.gitkeep` only | Target for `V100__dev_seed_data.sql` |

---

## 2. Application Parity Rules Reused by `V100__dev_seed_data.sql` & `DemoTicketBootstrapRunner`

1. **Frozen Seat Price Formula (`PricingService.calculateSeatPrice`, Prompt #9):**
   - `ROUND(shows.base_price * seat_categories.default_multiplier, 2)` (`HALF_UP` scale-2 decimal arithmetic; matches PostgreSQL `ROUND(numeric, 2)` for positive prices).
   - Seed `show_seats` rows start as `status = 'AVAILABLE'` (`held_by_user_id = NULL`, `hold_expires_at = NULL`, `screen_id = shows.screen_id`) ahead of subsequent scenario holds/bookings.
2. **Booking Totals & Convenience Fee (`PricingService` & `chk_bk_total_math`, Prompt #10):**
   - `convenience_fee = LEAST(ROUND(ticket_subtotal * 0.10, 2), 150.00)`
   - `total_price = GREATEST(0.00, ticket_subtotal + convenience_fee - discount_amount)`
   - References: `"CP-DEMO-..."` within `VARCHAR(24)`.
3. **Password Hashing (`CoreBeansConfig` + `fn_register_customer`, Prompt #7):**
   - Spring uses `BCryptPasswordEncoder($2A, 12)`; `pgcrypto` is installed in schema `public` (`infra/postgres/01-init-roles.sh` line 58), so `crypt('<password>', gen_salt('bf', 12))` emits `$2a$12$...` satisfying both Spring login and `fn_register_customer`'s `^\$2[aby]\$12\$[./A-Za-z0-9]{53}$` check.
4. **QR Token Signing & Approach A Hash (`QrTokenService`, Prompt #11 / #12):**
   - Payload format: `v<keyVersion>.<ticketCode>.<bookingId>.<qrNonce>.<base64UrlHmac>` where `ticket_code` matches `^TKT-[0-9A-HJKMNP-TV-Z]{16}$`, stored alongside `LOWER(SHA-256(qrPayload))` in `tickets.qr_token_hash CHAR(64)`.
   - `V100` leaves confirmed active demo bookings (`CP-DEMO-CONF-A01`, `CP-DEMO-CONF-B02`, `CP-DEMO-ZERO-E01`) without `tickets` rows so `@Profile("dev | local") DemoTicketBootstrapRunner` creates real HMAC-signed `ACTIVE` `M_TICKET` passes at runtime.
5. **Poster URLs:**
   - Neutral non-resolving synthetic `.invalid` URLs (`https://placehold.invalid/posters/<slug>.svg`, theaters `https://placehold.invalid/theaters/<slug>.svg`) so zero real brands/CDNs are referenced and the frontend fallback gradient renders cleanly.

---

## 3. Exact Column Lists (`V1__baseline.sql` Section 8.5)

- **`cities`**: `(name, state, is_popular)`
- **`genres`**: `(name)`
- **`languages`**: `(code, name)`
- **`formats`**: `(code, name)`
- **`movies`**: `(title, description, duration_minutes, certification, rating, votes_count, release_date, poster_url, trailer_url, is_active)` — initial `rating=0.0, votes_count=0`, maintained solely by `trg_reviews_sync`.
- **`movie_genres`**: `(movie_id, genre_id)`
- **`movie_languages`**: `(movie_id, language_id)`
- **`movie_formats`**: `(movie_id, format_id)`
- **`movie_cast`**: `(movie_id, person_name, role_type ['ACTOR'|'DIRECTOR'|'CREW'], character_name, display_order)`
- **`theaters`**: `(city_id, name, area, address, timezone, logo_url, allows_cancellation, is_active)`
- **`screens`**: `(theater_id, name, total_seats, sound_type)`
- **`screen_formats`**: `(screen_id, format_id)`
- **`seat_categories`**: `(name, default_multiplier, display_order)`
- **`seats`**: `(screen_id, seat_category_id, seat_number, seat_row, seat_col, is_active)`
- **`shows`**: `(movie_id, screen_id, language_id, format_id, start_at, end_at, buffer_minutes, cleaning_end_at, base_price, status)`
- **`show_seats`**: `(show_id, seat_id, screen_id, price, status, held_by_user_id, hold_expires_at, version)`
- **`coupons`**: `(code, description, discount_type, discount_value, max_discount, min_order_amount, valid_from, valid_until, usage_limit, used_count [must start 0], max_uses_per_user, is_active)`
- **`users`**: `(role_id, name, email, password, phone, whatsapp_number, whatsapp_opt_in, whatsapp_opted_in_at, whatsapp_consent_source, ticket_mode, fb_preference, is_active, authz_version, created_at, updated_at)`
- **`reviews`**: `(user_id, movie_id, rating [1..10], comment, created_at, updated_at)`
- **`bookings`**: `(booking_reference, user_id, show_id, coupon_id, ticket_subtotal, convenience_fee, discount_amount, total_price, status, idempotency_key, created_at, hold_expires_at, confirmed_at, cancelled_at, version)`
- **`booking_seats`**: `(booking_id, show_id, seat_id, seat_price, seat_number_snapshot, seat_category_snapshot)`
- **`booking_status_history`**: `(booking_id, old_status, new_status, reason, changed_at)`
- **`payments`**: `(booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, created_at, paid_at)`
- **`coupon_usage`**: `(coupon_id, user_id, booking_id, discount_applied, used_at)`
- **`tickets`**: `(booking_id, ticket_code, qr_nonce, key_version, qr_token_hash, delivery_mode, status, issued_at, scanned_at, scanned_by_user_id, voided_at)`
- **`refunds`**: `(payment_id, booking_id, refund_mode, amount, refund_status, reason, refund_ref, initiated_by_user_id, created_at, completed_at)`
- **`notifications`**: `(user_id, booking_id, event_type, channel, delivery_mode, destination_masked, template_name, rendered_message, idempotency_key, in_app_read, status, is_auto_retry_safe, provider_message_id, last_reserved_attempt_seq, retry_count, locked_by, locked_until, lease_token, next_retry_at, failure_reason, created_at, updated_at, sent_at, delivered_at)`
- **`notification_delivery_attempts`**: `(notification_id, attempt_number, delivery_mode ['TEST'|'LIVE'], http_status, provider_status, provider_message_id, error_code, error_detail, attempted_at)`
- **`audit_logs`**: `(actor_user_id, action, entity_type, entity_id, provider_message_id, webhook_status, provider_event_at, biz_opaque_ref, event_dedup_key, details, created_at)`
