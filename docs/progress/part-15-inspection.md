# Prompt #15 — Step 1 Inspection Report (Reviews, Dashboard, Payments Monitor, Audit Logs & Reports)

## 1. Existing Classes & Database Schema Observed

### 1.1 Existing Classes
- Reviews: [Review.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/review/Review.java), [ReviewRepository.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/review/ReviewRepository.java) (no `ReviewService`, `ReviewController`, or `AdminReviewController` yet).
- Cache Eviction: [CatalogCacheService.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/catalog/CatalogCacheService.java) exposes `evictCatalogCachesAfterCommit()`, clearing `cache:cities:all` and scanning `cache:movies:city:*`.
- Payments & Refunds: [Payment.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/payment/Payment.java), [PaymentRepository.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/payment/PaymentRepository.java), [PaymentStatus.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/payment/PaymentStatus.java), [PaymentMethod.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/payment/PaymentMethod.java).
- Audit Logs: [AuditLog.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/common/AuditLog.java), [AuditLogRepository.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/common/AuditLogRepository.java), [AuditService.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/common/AuditService.java).
- Admin Package (`com.cinepulse.admin`): `AdminBookingController`, `AdminBookingDtos`, `BookingLifecycleService`, `PerBookingShowCancellationExecutor`, `ShowCancellationService`.

### 1.2 DDL & Triggers (`backend/src/main/resources/db/migration/common/V1__baseline.sql`)
- **`public.reviews`** (`377-386`): `id`, `user_id`, `movie_id`, `rating SMALLINT CHECK (1..10)`, `comment TEXT`, `created_at`, `updated_at`, `CONSTRAINT uq_rev_um UNIQUE (user_id, movie_id)`.
- **`fn_sync_movie_rating()` / `trg_reviews_sync`** (`564-605`): PostgreSQL trigger on `AFTER INSERT OR UPDATE OR DELETE ON reviews` maintaining `movies.rating` (`ROUND(AVG(rating), 1)`) and `movies.votes_count` automatically. Application code must NEVER write `movies.rating` or `movies.votes_count`.
- **`public.movies`** (`92-104`): `rating NUMERIC(3,1) DEFAULT 0.0`, `votes_count INT DEFAULT 0`, `is_active BOOLEAN`.
- **`public.payments`** (`296-314`): `payment_mode = 'MOCK'`, `provider_code = 'MOCK_GATEWAY'`, `payment_status IN ('PENDING','SUCCESS','FAILED','CANCELLED','TIMED_OUT')`, `payment_method IN ('UPI','CARD','NET_BANKING','WALLET')`, `paid_at` non-null iff `SUCCESS`.

### 1.3 Review Policy Confirmation (Spec Section 4.9 lines 246–258)
- Section `4.9` specifies: `rating` integer `1..10`, `comment <= 1000` characters, one review per `(user_id, movie_id)` (`409 Conflict`), `PUT` updates `{ rating, comment }` only and rejects `movieId` in body (`400`).
- **No prior-booking prerequisite** exists in Section `4.9`; per Prompt #15 instructions, no booking requirement is imposed.

## 2. Spec Section 8.6 Analytical & Reporting Queries Found (`research/bms_dbms.txt` lines 2134–2220)

| # | Spec Query | CTEs / Join Structure | Parameters to Bind in Java Services |
|---|---|---|---|
| **1** | **Two-Stage CTE Movie / Dashboard Financials** (`2136–2178`) | `booking_payments` (`SUM(amount) WHERE payment_status = 'SUCCESS'` by `booking_id`) LEFT JOINED separately with `booking_refunds` (`PROCESSED`, `INITIATED`, `FAILED` count by `booking_id`) into `booking_financials`, then joined cleanly onto `bookings` / `shows` / `movies` / `theaters`. Eliminates payment × refund × seat row multiplication. | `from` (`LocalDate`, default last 30 days in effective zone), `to` (`LocalDate`, default today in effective zone), optional `cityId` (`BIGINT`), interpreted in `Asia/Kolkata` (or city theater's timezone when `cityId` is provided, defaulting to `'Asia/Kolkata'`). |
| **2** | **RIGHT JOIN Cities Theatre Audit** (`2180–2185`) | `theaters RIGHT JOIN cities` auditing theatre counts across all cities (`0` included). | Read-only SQL pattern reference (`AdminCity` coverage already exists). |
| **3** | **Fan-Out-Safe Above-Average Show Net Revenue** (`2187–2220`) | `bp` (`SUCCESS` payments per `booking_id`) + `br` (`PROCESSED` refunds per `booking_id`) -> `booking_net` per `show_id` -> `show_revenues` (`SCHEDULED`, `COMPLETED`), filtering `show_net_revenue > AVG(show_net_revenue)` (plus `bookedSeats` aggregated separately from `show_seats` / `booking_seats` per `show_id` for show revenue & occupancy reports). | `from`, `to` (inclusive `show` local dates in `t.timezone`, `from <= to`, max range `366` days), optional `cityId`. |

## 3. Target Endpoints Added in Prompt #15
- **Reviews:** `GET /api/v1/movies/{id}/reviews`, `POST /api/v1/movies/{id}/reviews`, `PUT /api/v1/movies/{id}/reviews/{reviewId}`, `DELETE /api/v1/movies/{id}/reviews/{reviewId}`, `GET /api/v1/admin/reviews`, `DELETE /api/v1/admin/reviews/{id}`
- **Admin Operations:** `GET /api/v1/admin/dashboard/stats`, `GET /api/v1/admin/payments`, `GET /api/v1/admin/audit-logs`, `GET /api/v1/admin/reports/shows-revenue`, `GET /api/v1/admin/reports/occupancy`, `GET /api/v1/admin/reports/export`
