# Part 10 Inspection Notes — Booking Hold Domain, Locks & Expiry Sweeper

## 1. Existing `com.cinepulse.booking` Entities & Repositories

- `Booking` ([Booking.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/booking/Booking.java)): mapped to `public.bookings` with `bookingReference` (`VARCHAR(24)`, unique, `updatable = false`), `user`, `show`, `coupon` (nullable), `ticketSubtotal`, `convenienceFee`, `discountAmount`, `totalPrice`, `status` (`BookingStatus`), `idempotencyKey` (`UUID`, unique, `updatable = false`), `createdAt` (`updatable = false`), `holdExpiresAt` (`updatable = false`), `confirmedAt`, `cancelledAt`, `@Version version`.
  - No public/package constructor or mutators exist yet; Prompt #10 will add package-safe construction/transition helpers matching database triggers.
- `BookingSeat` ([BookingSeat.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/booking/BookingSeat.java)) & `BookingSeatId` ([BookingSeatId.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/booking/BookingSeatId.java)): `@Immutable` append-only seat snapshot row mapped to `public.booking_seats` (`booking_id`, `seat_id` embedded PK; `show_id`, `seat_price`, `seat_number_snapshot`, `seat_category_snapshot`).
- `BookingStatus` ([BookingStatus.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/booking/BookingStatus.java)): `HOLD, CONFIRMED, CANCELLED, EXPIRED, FAILED`.
- `BookingStatusHistory` ([BookingStatusHistory.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/booking/BookingStatusHistory.java)): `@Immutable` append-only audit row mapped to `public.booking_status_history` (`id`, `booking_id`, `old_status`, `new_status`, `reason`, `changed_at`).
- `BookingRepository` ([BookingRepository.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/booking/BookingRepository.java)): currently empty `JpaRepository<Booking, Long>`.
- `CinepulseApplication` ([CinepulseApplication.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/CinepulseApplication.java)) & `CoreBeansConfig` ([CoreBeansConfig.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/config/CoreBeansConfig.java)): `@EnableScheduling` is not yet configured anywhere.

## 2. Database Schema, Grants & Section 8.6 / 8.8 Triggers (`V1__baseline.sql`)

### Tables & Constraints
- **`public.bookings`**:
  - `UNIQUE (id, show_id)` (`uq_bookings_id_show`), `UNIQUE (id, user_id)` (`uq_bookings_id_user`), `UNIQUE (booking_reference)`, `UNIQUE (idempotency_key)`.
  - `chk_bk_total_math`:
    `convenience_fee = LEAST(ROUND(ticket_subtotal * 0.10, 2), 150.00)` and `total_price = GREATEST(0.00, ticket_subtotal + convenience_fee - discount_amount)`.
  - `chk_bk_hold_ts`: `(status <> 'HOLD') OR (hold_expires_at IS NOT NULL)`.
  - `chk_bk_cancelled_ts`: `(status <> 'CANCELLED') OR (cancelled_at IS NOT NULL)`.
  - Grants to `cinepulse_app`: `SELECT, INSERT, UPDATE` (no `DELETE`).
- **`public.booking_seats`**:
  - `PRIMARY KEY (booking_id, seat_id)`, `fk_bs_booking_show -> bookings(id, show_id)`, `fk_bs_show_seat -> show_seats(show_id, seat_id)`.
  - Grants to `cinepulse_app`: strictly append-only `SELECT, INSERT`.
- **`public.booking_status_history`**:
  - Exact columns: `id`, `booking_id`, `old_status`, `new_status`, `reason`, `changed_at` (Note: does NOT have a `changed_by_user_id` column).
  - Grants to `cinepulse_app`: strictly append-only `SELECT, INSERT`.
  - Convention (verified in `fn_release_expired_holds`): transitions write `('HOLD', 'EXPIRED', '10-minute seat hold TTL elapsed')`; new hold creation writes `(NULL, 'HOLD', ...)`; hold cancellation writes `('HOLD', 'CANCELLED', ...)`.
- **`public.show_seats`**:
  - `UNIQUE (show_id, seat_id)` (`uq_show_seats`).
  - `chk_ss_hold_fields`: `(status = 'HOLD' AND held_by_user_id IS NOT NULL AND hold_expires_at IS NOT NULL) OR (status IN ('AVAILABLE', 'BOOKED') AND held_by_user_id IS NULL AND hold_expires_at IS NULL)`.
  - Grants to `cinepulse_app`: `SELECT, INSERT, DELETE` plus column-restricted `UPDATE (status, held_by_user_id, hold_expires_at, version)` (`price` excluded).

### Active Database Triggers & Stored Procedures
- `trg_bookings_enforce_lifecycle` (`BEFORE INSERT OR UPDATE` -> `fn_enforce_booking_lifecycle`):
  - `INSERT` must have `status = 'HOLD'` and `hold_expires_at IS NOT NULL`.
  - Immutable: `id`, `user_id`, `show_id`, `idempotency_key`, `hold_expires_at`, `created_at`, `booking_reference`.
  - Terminal states (`CANCELLED`, `EXPIRED`, `FAILED`) reject any update.
  - `HOLD` can transition to `CONFIRMED | CANCELLED | EXPIRED | FAILED`. `CANCELLED` requires non-null `cancelled_at`.
- `trg_bookings_protect_financials` (`BEFORE UPDATE OR DELETE` -> `fn_protect_booking_financials`):
  - Rejects `DELETE`; blocks financial/identifier mutations whenever `OLD.status <> 'HOLD' OR NEW.status <> 'HOLD'`.
- `trg_show_seats_enforce_lifecycle` (`BEFORE INSERT OR UPDATE` -> `fn_enforce_show_seat_lifecycle`):
  - Prohibits mutating `price` or identifiers; permits `AVAILABLE -> HOLD`, `HOLD -> BOOKED | AVAILABLE`, `BOOKED -> AVAILABLE`; enforces `held_by_user_id` / `hold_expires_at` consistency.
- Deferred Constraint Triggers (`fn_verify_seat_booking_coupling` on `show_seats`, `bookings`, `booking_seats`):
  - At `COMMIT`, verifies `HOLD` seat has `active_count = 1` with `bookings.status = 'HOLD'` owned by `held_by_user_id`; `HOLD` booking has all its seats `HOLD` owned by `booking.user_id`; terminal (`CANCELLED`, `EXPIRED`, `FAILED`) booking leaves zero unowned `HOLD`/`BOOKED` seats; `AVAILABLE` seat has zero active (`HOLD`/`CONFIRMED`) bookings.
- `public.fn_release_expired_holds(p_batch_size INT DEFAULT 100)`:
  - `SECURITY INVOKER`, granted to `cinepulse_app`.
  - Two-phase global lock order (`candidate_ids` unlocked -> `bookings` `ORDER BY b.id ASC FOR UPDATE OF b SKIP LOCKED` -> `show_seats` `ORDER BY ss.show_id ASC, ss.seat_id ASC FOR UPDATE OF ss`), updates `show_seats` -> `AVAILABLE`, `bookings` -> `EXPIRED`, inserts `booking_status_history`, and returns 5 typed columns: `(booking_id BIGINT, show_id BIGINT, seat_id BIGINT, user_id BIGINT, idempotency_key UUID)` (`show_id`/`seat_id` nullable for zero-seat orphan bookings).

## 3. Existing Reusable Infrastructure Observed
- `ShowService.requireBookableShow(long showId)` ([ShowService.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/show/ShowService.java#L865-L881)): validates `showId > 0`, `SCHEDULED`, future `start_at`, `movie.isActive`, and `theater.isActive`.
- `IdempotencyKeyValidator.requireUuid(String)` ([IdempotencyKeyValidator.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/common/IdempotencyKeyValidator.java)): parses UUID header or throws `400 INVALID_IDEMPOTENCY_KEY`.
- `RateLimiter` ([RateLimiter.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/common/RateLimiter.java)): fixed-minute Redis counter throwing `TooManyRequestsException` (`429` + `Retry-After`) and failing open on Redis outage. Note key pattern in `RateLimiter` matches `RedisKeys.rateLimitHold(userId)` (`"ratelimit:hold:" + userId`) when invoked with prefix `"ratelimit:hold:"` or checking its implementation.
- `RedisGuard` ([RedisGuard.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/common/RedisGuard.java)): wraps Resilience4j `redisSeatLock` circuit breaker (`callOrFallback`, `currentState()`).
- `RedisKeys` ([RedisKeys.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/common/RedisKeys.java)) & `RedisScripts` ([RedisScripts.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/common/RedisScripts.java)): already define `holdSeat(showId, seatId)`, `holdValue(userId, idempotencyKey)`, and `executeCompareAndDelete(key, expectedValue)`.
- `DataSourceConfig` ([DataSourceConfig.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/config/DataSourceConfig.java)): exposes primary `HikariDataSource` (`cinepulse-app-pool`), whose `getHikariPoolMXBean()` provides live `activeConnections` and `totalConnections` / `maximumPoolSize` for degraded-mode pool shedding (`503 SERVICE_UNAVAILABLE`).
