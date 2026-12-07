# Part 11 Inspection Notes — Coupons, MOCK Payments, Atomic Confirmation, QR Tokens & Notification Outbox Writer

## 1. Existing Classes & Packages Audited

### `com.cinepulse.coupon`
- `Coupon` ([Coupon.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/coupon/Coupon.java)): JPA entity mapped to `public.coupons` (read-only getters currently; no constructors or mutators yet).
- `CouponUsage` ([CouponUsage.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/coupon/CouponUsage.java)): JPA entity mapped to `public.coupon_usage` using scalar `userId` and `bookingId` (`updatable = false`) to preserve an acyclic module DAG (`booking -> coupon`).
- `DiscountType` ([DiscountType.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/coupon/DiscountType.java)): `PERCENTAGE`, `FLAT`.
- `CouponRepository` / `CouponUsageRepository`: empty `JpaRepository` interfaces. No `CouponService`, `CouponController`, `AdminCouponController`, or DTOs exist yet.

### `com.cinepulse.payment`
- `Payment` ([Payment.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/payment/Payment.java)): JPA entity mapped to `public.payments` with immutable attributes (`updatable = false` on `booking`, `idempotencyKey`, `paymentMode`, `providerCode`, `amount`, `paymentMethod`, `transactionRef`, `createdAt`) and mutable `paymentStatus` / `paidAt` (`PENDING -> terminal`).
- `PaymentMethod` ([PaymentMethod.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/payment/PaymentMethod.java)): `UPI`, `CARD`, `NET_BANKING`, `WALLET`.
- `PaymentProviderCode` ([PaymentProviderCode.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/payment/PaymentProviderCode.java)): `MOCK_GATEWAY`.
- `PaymentStatus` ([PaymentStatus.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/payment/PaymentStatus.java)): `PENDING`, `SUCCESS`, `FAILED`, `CANCELLED`, `TIMED_OUT`.
- `PaymentRepository`: empty `JpaRepository` interface. No `PaymentProvider`, `MockPaymentProvider`, `PaymentService`, `PaymentController`, or DTOs exist yet.

### `com.cinepulse.ticket`
- `Ticket` ([Ticket.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/ticket/Ticket.java)): JPA entity mapped to `public.tickets` with `updatable = false` on `booking`, `ticketCode`, `qrNonce`, `keyVersion`, `qrTokenHash` (`SqlTypes.CHAR`, length 64), `deliveryMode` (`TicketDeliveryMode`), `issuedAt`.
- `TicketStatus` ([TicketStatus.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/ticket/TicketStatus.java)): `ACTIVE`, `USED`, `VOIDED`.
- `TicketRepository`: empty `JpaRepository` interface. No `QrTokenService`, controllers, or DTOs exist yet.

### `com.cinepulse.notification`
- `Notification` ([Notification.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/notification/Notification.java)): JPA entity mapped to `public.notifications`.
- `NotificationDeliveryAttempt` ([NotificationDeliveryAttempt.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/notification/NotificationDeliveryAttempt.java)): `@Immutable` entity mapped to `public.notification_delivery_attempts` (`deliveryMode` limited to `TEST` | `LIVE` in DDL).
- `NotificationChannel` (`IN_APP`, `WHATSAPP`), `NotificationEventType` (`BOOKING_CONFIRMED`, `BOOKING_CANCELLED`, `REFUND_PROCESSED`, `HOLD_EXPIRED`), `NotificationStatus` (`PENDING`, `MOCK_GENERATED`, `QUEUED`, `SENDING`, `ACCEPTED_BY_PROVIDER`, `SENT`, `DELIVERED`, `READ`, `FAILED`, `DELIVERY_UNKNOWN`, `SKIPPED_NO_CONSENT`, `UNAVAILABLE`).
- `NotificationRepository` / `NotificationDeliveryAttemptRepository`: empty `JpaRepository` interfaces. No `NotificationOutboxWriter` exists yet.

### Existing Cross-Cutting Foundations
- `PricingService` ([PricingService.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/pricing/PricingService.java)): already implements `calculateSeatPrice`, `calculateSubtotal`, `calculateConvenienceFee`, and `calculateTotalPrice` matching PostgreSQL `chk_bk_total_math`.
- `RedisSeatLockService`, `RedisKeys`, `RedisScripts`: ownership-verified Lua compare-and-delete (`hold:show:{showId}:seat:{seatId}`, value `"{userId}:{idempotencyKey}"`).
- `SecurityConfig`: `GET /api/v1/offers/**` already `permitAll()`; `/api/v1/admin/**` requires `ROLE_ADMIN`; all other `/api/v1/**` routes require authentication.
- `AppProperties.Security`: `ticketHmacKeys` (`Map<Integer, String>`), `ticketActiveKeyVersion` (`int`, default `1`), startup-validated (`>= 32` bytes per key) by `FailFastModeValidator`.

---

## 2. Authoritative DDL Columns, Constraints, Grants & Triggers (`V1__baseline.sql`)

### `public.coupons`
- Columns: `id BIGSERIAL PK`, `code VARCHAR(32) NOT NULL UNIQUE`, `description VARCHAR(255) NOT NULL`, `discount_type VARCHAR(16) NOT NULL`, `discount_value NUMERIC(10,2) NOT NULL`, `max_discount NUMERIC(10,2)` (nullable), `min_order_amount NUMERIC(10,2) NOT NULL DEFAULT 0.00`, `valid_from TIMESTAMPTZ NOT NULL`, `valid_until TIMESTAMPTZ NOT NULL`, `usage_limit INT NOT NULL DEFAULT 1000`, `used_count INT NOT NULL DEFAULT 0`, `max_uses_per_user INT NOT NULL DEFAULT 1`, `is_active BOOLEAN NOT NULL DEFAULT TRUE`.
- Checks: `discount_type IN ('PERCENTAGE', 'FLAT')`, `discount_value > 0`, `valid_until > valid_from`, `usage_limit > 0`, `used_count >= 0`, `used_count <= usage_limit` (`chk_coupons_used_le_limit`), `max_uses_per_user > 0`. Note: DDL has no `title` column and no restriction columns (`movie_id`, `theater_id`, etc.).
- Grants (`cinepulse_app`): `SELECT, INSERT, UPDATE, DELETE`.
- Triggers: `trg_coupons_protect_used_count` (`BEFORE INSERT OR UPDATE` — new coupons must start with `used_count = 0`; updates may only increment `used_count` by `+1` and `<= usage_limit`); `trg_coupons_verify_ledger` (`CONSTRAINT TRIGGER ... DEFERRABLE INITIALLY DEFERRED` verifying `used_count == COUNT(coupon_usage)`).

### `public.coupon_usage`
- Columns: `id BIGSERIAL PK`, `coupon_id BIGINT NOT NULL REFERENCES coupons(id) ON DELETE RESTRICT`, `user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE RESTRICT`, `booking_id BIGINT NOT NULL UNIQUE REFERENCES bookings(id) ON DELETE RESTRICT`, `discount_applied NUMERIC(10,2) NOT NULL CHECK (discount_applied >= 0)`, `used_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`.
- Composite FK: `fk_cu_booking_user FOREIGN KEY (booking_id, user_id) REFERENCES bookings(id, user_id) ON DELETE RESTRICT ON UPDATE CASCADE`.
- Triggers: `trg_coupon_usage_enforce_per_user` (deferred, locks `coupons FOR UPDATE` then checks per-user count `<= max_uses_per_user`), `trg_coupon_usage_verify_ledger`, `trg_coupon_usage_verify_booking` (deferred, requires `coupon_usage.coupon_id == bookings.coupon_id` and `bookings.status IN ('CONFIRMED', 'CANCELLED')`).

### `public.bookings`
- Columns: `id`, `booking_reference VARCHAR(24) UNIQUE`, `user_id`, `show_id`, `coupon_id`, `ticket_subtotal`, `convenience_fee`, `discount_amount`, `total_price`, `status ('HOLD'|'CONFIRMED'|'CANCELLED'|'EXPIRED'|'FAILED')`, `idempotency_key UUID UNIQUE`, `created_at`, `hold_expires_at`, `confirmed_at`, `cancelled_at`, `version`.
- Checks: `chk_bk_total_math` enforces `convenience_fee = LEAST(ROUND(ticket_subtotal * 0.10, 2), 150.00)` and `total_price = GREATEST(0.00, ticket_subtotal + convenience_fee - discount_amount)`.
- Triggers: `trg_bookings_enforce_lifecycle`, `trg_bookings_protect_financials` (blocks financial updates unless BOTH `OLD.status = 'HOLD'` AND `NEW.status = 'HOLD'`), `trg_bookings_verify_coupling`, `trg_bookings_verify_coupon_usage`.
  - Consequence for Step 2/6 in `SUCCESS` flow: updating `coupon_id`, `discount_amount`, and `total_price` MUST occur while `bookings.status = 'HOLD'` BEFORE inserting `payments` and BEFORE transitioning `bookings.status` `HOLD -> CONFIRMED`.

### `public.payments`
- Columns: `id BIGSERIAL PK`, `booking_id BIGINT NOT NULL`, `idempotency_key UUID NOT NULL UNIQUE`, `payment_mode VARCHAR(16) NOT NULL DEFAULT 'MOCK'`, `provider_code VARCHAR(32) NOT NULL DEFAULT 'MOCK_GATEWAY'`, `amount NUMERIC(10,2) NOT NULL CHECK (amount >= 0)`, `payment_method VARCHAR(24) NOT NULL`, `payment_status VARCHAR(16) NOT NULL DEFAULT 'PENDING'`, `transaction_ref VARCHAR(64) NOT NULL UNIQUE`, `created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`, `paid_at TIMESTAMPTZ`.
- Checks & Indexes: `payment_mode = 'MOCK'`, `provider_code = 'MOCK_GATEWAY'`, `payment_method IN ('UPI', 'CARD', 'NET_BANKING', 'WALLET')`, `payment_status IN ('PENDING', 'SUCCESS', 'FAILED', 'CANCELLED', 'TIMED_OUT')`, `chk_pay_paid_at_strict` (`SUCCESS` <-> `paid_at IS NOT NULL`), `uq_one_success_payment_per_booking` partial unique index `(booking_id) WHERE payment_status = 'SUCCESS'`.
- Spec `transactionRef` format check: Section 4.16 explicitly names `SIM-TXN-...`; `VARCHAR(64) NOT NULL UNIQUE` supports `"SIM-TXN-" + 12 uppercase Crockford Base32 chars`.
- Trigger `trg_payments_protect_success`: must insert strictly `PENDING` with `paid_at IS NULL`, `booking.status = 'HOLD'`, and `amount = booking.total_price`; transitions strictly `PENDING -> SUCCESS | FAILED | CANCELLED | TIMED_OUT`; terminal rows are completely immutable (`UPDATE` and `DELETE` rejected).

### `public.tickets`
- Columns: `id BIGSERIAL PK`, `booking_id BIGINT NOT NULL UNIQUE`, `ticket_code VARCHAR(32) NOT NULL UNIQUE`, `qr_nonce VARCHAR(32) NOT NULL`, `key_version INT NOT NULL DEFAULT 1 CHECK (key_version >= 1)`, `qr_token_hash CHAR(64) NOT NULL UNIQUE`, `delivery_mode VARCHAR(24) NOT NULL CHECK (delivery_mode IN ('M_TICKET', 'BOX_OFFICE_PICKUP'))`, `status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'USED', 'VOIDED'))`, `issued_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`, `scanned_at`, `scanned_by_user_id`, `voided_at`.
- Grants (`cinepulse_app`): `SELECT, INSERT` + `UPDATE (status, scanned_at, scanned_by_user_id, voided_at)`.
- Trigger `trg_tickets_protect_lifecycle`: `INSERT` must have `status = 'ACTIVE'`, null scan/void metadata, `bookings.status = 'CONFIRMED'`, and a `payments` row with `payment_status = 'SUCCESS'`.

### `public.notifications` & `public.notification_delivery_attempts`
- `notifications` columns: `id`, `user_id`, `booking_id`, `event_type ('BOOKING_CONFIRMED'|'BOOKING_CANCELLED'|'REFUND_PROCESSED'|'HOLD_EXPIRED')`, `channel ('IN_APP'|'WHATSAPP')`, `delivery_mode ('MOCK'|'TEST'|'LIVE')`, `destination_masked VARCHAR(32)`, `template_name VARCHAR(64)`, `rendered_message TEXT`, `idempotency_key VARCHAR(80) UNIQUE`, `in_app_read BOOLEAN`, `status ('PENDING'|'MOCK_GENERATED'|'QUEUED'|'SENDING'|'ACCEPTED_BY_PROVIDER'|'SENT'|'DELIVERED'|'READ'|'FAILED'|'DELIVERY_UNKNOWN'|'SKIPPED_NO_CONSENT'|'UNAVAILABLE')`, `is_auto_retry_safe BOOLEAN`, `provider_message_id`, `last_reserved_attempt_seq`, `retry_count`, `locked_by`, `locked_until`, `lease_token`, `next_retry_at`, `failure_reason`, `created_at`, `updated_at`, `sent_at`, `delivered_at`.
- Outbox rules in Prompt #11 (`MOCK` mode): `IN_APP` inserts `delivery_mode = 'MOCK'` (or app WhatsApp mode per channel; note DDL default `'MOCK'` covers `IN_APP` cleanly), `status = 'DELIVERED'`, `idempotency_key = "BOOKING_CONFIRMED:<bookingId>:IN_APP"`; `WHATSAPP` inserts `delivery_mode = <MOCK|TEST>`, `status = 'MOCK_GENERATED'` in `MOCK` mode or `'QUEUED'` in `TEST` mode, `template_name = properties.whatsapp().templateName()` (`cinepulse_booking_confirmed_v1`), `idempotency_key = "BOOKING_CONFIRMED:<bookingId>:WHATSAPP"`, with `0` rows inserted into `notification_delivery_attempts`.

---

## 3. Carried-Over Open Questions & Spec Reconciliations

1. **Coupon Usage Restoration on `CONFIRMED -> CANCELLED`:** Resolved in Prompt #5.1 Decisions (`decisions.md`): coupon usage (`coupon_usage` / `coupons.used_count`) is **not** restored on cancellation of a confirmed booking.
2. **Coupon Discount Base & Zero-Amount Cap:** Spec Section 4.15 states `ticketSubtotal >= minOrderAmount`, discount `capped at maxDiscount and never exceeding payable total` (`ticketSubtotal + convenienceFee`), and Step 4 + Test #71 require a `100%` / full-flat coupon to yield `totalPrice = 0.00` (`payments.amount = 0.00`). Computed discount applies against `payableTotal = ticketSubtotal + convenienceFee` (with `convenienceFee` computed from pre-discount `ticketSubtotal`) and caps at `min(rawDiscount, maxDiscount?, payableTotal)`.
3. **`MockPaymentProvider` `transactionRef` Format:** Spec Section 4.16 specifies `SIM-TXN-...`; using `"SIM-TXN-" + 12 uppercase CSPRNG Crockford Base32 chars`.
4. **Module DAG Preservation (`ArchitectureTest.topLevelModulesMustBeFreeOfCycles`):** Because `booking` imports `coupon`, `coupon` must not import `booking` (or `payment`/`ticket`/`notification`). `CouponService` reads booking hold metadata (`user_id`, `status`, `hold_expires_at`, `ticket_subtotal`, `convenience_fee`) directly via `JdbcTemplate` (matching `catalog` reading `public.shows` via native SQL).
