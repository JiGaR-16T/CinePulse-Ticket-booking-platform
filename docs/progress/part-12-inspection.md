# Prompt #12 — Workspace Inspection & DDL Audit

## 1. Step 0 Baseline Status
Verified immediately prior to Prompt #12 implementation (with portable `byte-buddy-agent` `<argLine>` in `backend/pom.xml`, zero `-DargLine` or custom test flags):
- **Backend (`Set-Location backend; .\mvnw.cmd -B clean verify`):** **179/179 passing** (**56** Surefire + **123** Failsafe, exit `0`, zero Byte Buddy/Mockito self-attach warnings).
- **Frontend (`Set-Location frontend; npm run lint; npm run test -- --run; npm run build`):** `eslint .` clean, Vitest `1 passed (1)`, `tsc -b && vite build` exited `0`.
- **Open items carried forward from `docs/progress/decisions.md`:** Confirmed-booking cancellation & `RefundService` (`MockRefundProvider` / Test `#71`), ticket retrieval/validation endpoints (`QrTokenService`), and admin show cancellation are implemented in this Prompt #12. Deferred items (`C13` `WhatsAppWebhookReconciler` + outbox dispatch worker, `notifications` read APIs, reviews, reports, dashboard, SMTP email) stay out of scope.

---

## 2. Existing Classes & Tests Across Target Modules

| Module | Existing Main Classes | Existing Test Classes |
|---|---|---|
| `com.cinepulse.booking` | `Booking`, `BookingController` (`/bookings/hold`, `/{id}/cancel-hold`), `BookingDtos`, `BookingRepository`, `BookingSeat`, `BookingSeatId`, `BookingSeatRepository`, `BookingService`, `BookingStatus`, `BookingStatusHistory`, `BookingStatusHistoryRepository`, `HoldExpiryScheduler`, `RedisSeatLockService` | `BookingHoldUnitTest`, `BookingFailureCleanupIT`, `BookingHoldAndSchedulerIT`, `BookingPoolSheddingAndScheduledSweepIT`, `BookingRedisDownFallbackIT`, `HoldExpiryAndConcurrencyIT` |
| `com.cinepulse.refund` | `Refund`, `RefundRepository`, `RefundStatus` (no service/provider/controller yet) | Covered at SQL/trigger level in `TriggersAndLifecycleIT` |
| `com.cinepulse.ticket` | `Ticket`, `TicketRepository`, `TicketStatus`, `QrTokenService` (no `TicketService` or controllers yet) | `QrTokenServiceTest`, `PaymentAtomicityAndOrderIT`, `PaymentSimulationOutcomeAndIdempotencyIT`, `TriggersAndLifecycleIT` |
| `com.cinepulse.payment` | `Payment`, `PaymentController`, `PaymentDtos`, `PaymentMethod`, `PaymentProvider`, `MockPaymentProvider`, `PaymentProviderCode`, `PaymentRepository`, `PaymentService`, `PaymentSettlementSteps`, `PaymentStatus` | `MockPaymentProviderTest`, `PaymentAtomicityAndOrderIT`, `PaymentNotificationOutboxIT`, `PaymentSimulationOutcomeAndIdempotencyIT`, `PaymentWhatsappTestModeOutboxIT`, `CouponFlowAndRaceIT` |
| `com.cinepulse.show` | `Show`, `ShowController`, `AdminShowController` (create/list/get only; cancel deferred), `ShowDtos`, `ShowRepository`, `ShowSeat`, `ShowSeatRepository`, `ShowSeatStatus`, `ShowService`, `ShowStatus` | `ShowValidationTest`, `ShowAndSeatLayoutIT` |
| `com.cinepulse.notification` | `Notification`, `NotificationChannel`, `NotificationDeliveryAttempt`, `NotificationDeliveryAttemptRepository`, `NotificationEventType`, `NotificationRepository`, `NotificationStatus`, `BookingNotificationOutbox`, `NotificationOutboxWriter` (`writeBookingConfirmedOutbox`) | `PaymentNotificationOutboxIT`, `PaymentWhatsappTestModeOutboxIT` |

---

## 3. Baseline DDL, Allowed Values, Triggers & 5-Tier Grants (`V1__baseline.sql`)

1. **`public.bookings` (`Group B`: `SELECT, INSERT, UPDATE`; NO `DELETE`):**
   - `status`: `'HOLD' | 'CONFIRMED' | 'CANCELLED' | 'EXPIRED' | 'FAILED'`
   - `chk_bk_hold_ts`, `chk_bk_confirmed_ts`, `chk_bk_cancelled_ts` (`cancelled_at IS NOT NULL` when `CANCELLED`), `chk_bk_total_math`.
   - `fn_enforce_booking_lifecycle` + `trg_bookings_enforce_lifecycle`: `HOLD -> CONFIRMED | CANCELLED | EXPIRED | FAILED`, `CONFIRMED -> CANCELLED` (`cancelled_at` required); terminal states immutable; `hold_expires_at` & identifiers immutable.
   - `fn_protect_booking_financials` + `trg_bookings_protect_financials`: financials (`coupon_id`, `ticket_subtotal`, `convenience_fee`, `discount_amount`, `total_price`) & `hold_expires_at` locked once leaving `HOLD`.
   - `fn_verify_coupon_usage_booking` (`DEFERRABLE`): `bookings` with a `coupon_usage` row must remain in `'CONFIRMED'` or `'CANCELLED'` with matching `coupon_id` (coupons remain consumed on cancellation; never deleted/reverted).

2. **`public.show_seats` (`Group A` base + column-restricted `UPDATE (status, held_by_user_id, hold_expires_at, version)`):**
   - `status`: `'AVAILABLE' | 'HOLD' | 'BOOKED'` (`price` is frozen and never updated by `cinepulse_app`).
   - `fn_enforce_show_seat_lifecycle`: allows `HOLD -> BOOKED | AVAILABLE` and `BOOKED -> AVAILABLE`, clearing `held_by_user_id` & `hold_expires_at` to `NULL` when not `'HOLD'`.

3. **`public.tickets` (`Group C`: `SELECT, INSERT`; NO `DELETE`; column-restricted `UPDATE (status, scanned_at, scanned_by_user_id, voided_at)`):**
   - `delivery_mode`: `'M_TICKET' | 'BOX_OFFICE_PICKUP'`
   - `status`: `'ACTIVE' | 'USED' | 'VOIDED'`
   - `chk_tkt_used_ts` (`scanned_at IS NOT NULL` when `USED`), `chk_tkt_void_ts` (`voided_at IS NOT NULL` when `VOIDED`).
   - `fn_protect_ticket_lifecycle`: `INSERT` strictly `ACTIVE` after `CONFIRMED` + `SUCCESS` payment; `UPDATE` strictly `ACTIVE -> USED | VOIDED`; terminal `'USED'` and `'VOIDED'` immutable.

4. **`public.refunds` (`Group B`: `SELECT, INSERT, UPDATE`; NO `DELETE`):**
   - `refund_mode`: `'MOCK'` ONLY (`CHECK (refund_mode = 'MOCK')`)
   - `amount`: `NUMERIC(10,2) CHECK (amount > 0)` (zero-amount `₹0.00` bookings cannot insert a `refunds` row)
   - `refund_status`: `'INITIATED' | 'PROCESSED' | 'FAILED'`
   - `chk_ref_done_ts`: `PROCESSED` iff `completed_at IS NOT NULL`; `INITIATED` | `FAILED` iff `completed_at IS NULL`.
   - `uq_refund_active_per_payment`: `UNIQUE (payment_id) WHERE refund_status IN ('INITIATED', 'PROCESSED')`.
   - `fk_ref_payment_booking`: `(payment_id, booking_id) -> payments(id, booking_id)`.
   - `fn_enforce_full_refund_invariant` (`trg_refunds_enforce_full`): rejects direct `INSERT` unless `refund_status = 'INITIATED'`, `completed_at IS NULL`, `refund_mode = 'MOCK'`, linked payment `payment_status = 'SUCCESS'`, `payment.amount > 0.00`, and `refund.amount = payment.amount`. Allows transitions `INITIATED -> PROCESSED | FAILED` and `FAILED -> PROCESSED`; once `PROCESSED`, immutable against updates/deletes.

5. **`public.booking_status_history` (`Group D`: append-only `SELECT, INSERT` ONLY):**
   - Records `old_status`, `new_status`, `reason`, `changed_at`.

6. **`public.notifications` (`Group B`: `SELECT, INSERT, UPDATE`):**
   - `event_type`: `'BOOKING_CONFIRMED' | 'BOOKING_CANCELLED' | 'REFUND_PROCESSED' | 'HOLD_EXPIRED'`
   - `channel`: `'IN_APP' | 'WHATSAPP'`, `delivery_mode`: `'MOCK' | 'TEST' | 'LIVE'`, `status` allows `'DELIVERED'`.
   - DDL + Spec Section 10 Flow 2 (`optional cancellation notification`) directly support writing `IN_APP` (`event_type = 'BOOKING_CANCELLED'`, `delivery_mode = 'MOCK'`, `status = 'DELIVERED'`, `idempotency_key = "BOOKING_CANCELLED:<bookingId>:IN_APP"`).

---

## 4. Module DAG Design (`ArchitectureTest`)
`ArchitectureTest.topLevelModulesMustBeFreeOfCycles` enforces an acyclic package graph across `com.cinepulse.*`:
- `com.cinepulse.ticket` sits above `{booking, show, catalog, common, config, user}` and exposes `TicketService`, `TicketController`, `AdminTicketController`, `TicketDtos`.
- `com.cinepulse.refund` sits above `{booking, common, config, payment, user}` and exposes `RefundProvider`, `MockRefundProvider`, `RefundService`, `AdminRefundController`, `RefundDtos`.
- `com.cinepulse.notification` extends `BookingNotificationOutbox` with `writeBookingCancelledInAppOutbox(...)`.
- `com.cinepulse.admin` implements `BookingPostPaymentPort` (defined cleanly in `com.cinepulse.booking`) and `ShowCancellationPort` (defined cleanly in `com.cinepulse.show`), hosting `BookingLifecycleService`, `ShowCancellationService`, and `AdminBookingController` above `{booking, catalog, common, config, notification, payment, refund, show, ticket, user}` — keeping `com.cinepulse.*` 100% cycle-free.
