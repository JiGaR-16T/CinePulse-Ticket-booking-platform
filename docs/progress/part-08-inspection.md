# CinePulse Prompt #8 — Workspace & Catalog Schema Inspection

## 1. Host & Baseline Verification
- **Host OS / Shell:** Windows (`OS=Windows_NT`), PowerShell 5.1 (`5.1.26100.9818`), Maven Wrapper `mvnw.cmd`.
- **Open Questions Carried Forward (`docs/progress/decisions.md`):**
  1. C13 `fn_reconcile_next_whatsapp_webhook` -> Java `WhatsAppWebhookReconciler` (later notification prompt).
  2. Retaining `coupon_usage` on `CONFIRMED -> CANCELLED` (booking/cancellation prompt).
  3. `BEFORE INSERT` hardening for `show_seats` / `coupons` (schema left unchanged per non-edit rule).
  4. Production email dispatch replacing dev-only `devResetToken` on `forgot-password` (notification prompt).

---

## 2. Existing Code Inventory (`com.cinepulse.catalog` & `com.cinepulse.show`)

### Catalog Entities & Repositories (`backend/src/main/java/com/cinepulse/catalog/`)
1. Entities (`@Entity`, immutable read-only skeletons from Prompt #6 — no public constructors/mutators yet):
   - `City` (`cities`)
   - `Genre` (`genres`)
   - `Language` (`languages`)
   - `Format` (`formats`)
   - `Movie` (`movies`)
   - `MovieGenre` + `MovieGenreId` (`movie_genres`)
   - `MovieLanguage` + `MovieLanguageId` (`movie_languages`)
   - `MovieFormat` + `MovieFormatId` (`movie_formats`)
   - `MovieCast` + `CastRoleType` (`movie_cast`, `ACTOR | DIRECTOR | CREW`)
   - `Theater` (`theaters`)
   - `Screen` (`screens`)
   - `ScreenFormat` + `ScreenFormatId` (`screen_formats`)
   - `SeatCategory` (`seat_categories`)
   - `Seat` (`seats`)
2. Repositories (`JpaRepository<..., Long>` with zero custom query methods yet):
   - `CityRepository`
   - `GenreRepository`
   - `LanguageRepository`
   - `FormatRepository`
   - `MovieRepository`
   - `TheaterRepository`
   - `ScreenRepository`
   - `SeatCategoryRepository`
   - `SeatRepository`
   *(Note: No repositories yet for link/cast tables `MovieGenre`, `MovieLanguage`, `MovieFormat`, `MovieCast`, `ScreenFormat`.)*
3. Controllers & Services: **None** in `com.cinepulse.catalog`.
4. Related `com.cinepulse.show` Entities/Repos (needed for derived-status queries and `screen_formats` show-reference checks):
   - `Show` (`shows`), `ShowStatus` (`SCHEDULED | CANCELLED | COMPLETED`), `ShowRepository`
   - `ShowSeat`, `ShowSeatStatus`, `ShowSeatRepository`

### Shared Infrastructure (`com.cinepulse.common`, `com.cinepulse.config`)
- `RedisKeys`: already defines `citiesAll()` (`"cache:cities:all"`) and `moviesByCityPage(long cityId, int page)` (`"cache:movies:city:" + cityId + ":p:" + page`).
- `RedisGuard`: Resilience4j circuit breaker wrapper (`callOrFallback`) logging `WARN` and falling back cleanly when Redis is unavailable.
- `AuditService`: `@Profile("!foundation-smoke")` append-only `audit_logs` writer (`record(...)`).
- `SecurityConfig`: already permits unauthenticated `GET` to `/api/v1/cities`, `/cities/**`, `/genres`, `/genres/**`, `/languages`, `/languages/**`, `/formats`, `/formats/**`, `/movies/**`, `/theaters/**`; enforces `hasRole("ADMIN")` on `/api/v1/admin/**`.

### Existing Tests Touching Catalog Tables
- No catalog HTTP/controller tests exist yet.
- `EntitySchemaValidationIT` validates Hibernate `ddl-auto=validate` against all 30 V1 tables.
- `GrantMatrixIT`, `TriggersAndLifecycleIT`, `Section88IntegrityIT`, `ViewIT`, `ReferenceDataIT` test SQL grants, `vw_city_show_schedule`, and FK/trigger rules.

---

## 3. Exact PostgreSQL 16 DDL Inventory (`V1__baseline.sql` Lines 62–211, 453–458)

| Table | Exact Columns & Types | Primary Key / Unique Keys | CHECKs / Foreign Keys / Indexes |
|---|---|---|---|
| `cities` | `id BIGSERIAL`, `name VARCHAR(100) NOT NULL`, `state VARCHAR(100) NOT NULL`, `is_popular BOOLEAN NOT NULL DEFAULT FALSE` | PK `(id)`; `uq_cities_name_state UNIQUE (name, state)` | Group A (`SELECT, INSERT, UPDATE, DELETE`) |
| `genres` | `id BIGSERIAL`, `name VARCHAR(64) NOT NULL` | PK `(id)`; `UNIQUE(name)` | Group A |
| `languages` | `id BIGSERIAL`, `code VARCHAR(16) NOT NULL`, `name VARCHAR(64) NOT NULL` | PK `(id)`; `UNIQUE(code)`, `UNIQUE(name)` | Group A |
| `formats` | `id BIGSERIAL`, `code VARCHAR(24) NOT NULL`, `name VARCHAR(64) NOT NULL` | PK `(id)`; `UNIQUE(code)`, `UNIQUE(name)` | Group A |
| `movies` | `id BIGSERIAL`, `title VARCHAR(255) NOT NULL`, `description TEXT`, `duration_minutes INT NOT NULL`, `certification VARCHAR(16) NOT NULL DEFAULT 'UA'`, `rating NUMERIC(3,1) NOT NULL DEFAULT 0.0`, `votes_count INT NOT NULL DEFAULT 0`, `release_date DATE NOT NULL`, `poster_url TEXT`, `trailer_url TEXT`, `is_active BOOLEAN NOT NULL DEFAULT TRUE` | PK `(id)` | `duration_minutes > 0`, `rating BETWEEN 0.0 AND 10.0`, `votes_count >= 0`; `idx_movies_rel (release_date, is_active)`, `idx_movies_title_trgm GIN(title gin_trgm_ops)` |
| `movie_genres` | `movie_id BIGINT NOT NULL`, `genre_id BIGINT NOT NULL` | PK `(movie_id, genre_id)` | `movie_id -> movies(id) ON DELETE CASCADE`, `genre_id -> genres(id) ON DELETE RESTRICT` |
| `movie_languages` | `movie_id BIGINT NOT NULL`, `language_id BIGINT NOT NULL` | PK `(movie_id, language_id)` | `movie_id -> movies(id) ON DELETE CASCADE`, `language_id -> languages(id) ON DELETE RESTRICT` |
| `movie_formats` | `movie_id BIGINT NOT NULL`, `format_id BIGINT NOT NULL` | PK `(movie_id, format_id)` | `movie_id -> movies(id) ON DELETE CASCADE`, `format_id -> formats(id) ON DELETE RESTRICT` |
| `movie_cast` | `id BIGSERIAL`, `movie_id BIGINT NOT NULL`, `person_name VARCHAR(120) NOT NULL`, `role_type VARCHAR(24) NOT NULL`, `character_name VARCHAR(120)`, `display_order INT NOT NULL DEFAULT 1` | PK `(id)` | `role_type IN ('ACTOR', 'DIRECTOR', 'CREW')`, `movie_id -> movies(id) ON DELETE CASCADE`; `idx_cast_movie (movie_id, display_order)` *(No `photo_url` column exists in DDL)* |
| `theaters` | `id BIGSERIAL`, `city_id BIGINT NOT NULL`, `name VARCHAR(255) NOT NULL`, `area VARCHAR(120)`, `address TEXT NOT NULL`, `timezone VARCHAR(64) NOT NULL DEFAULT 'Asia/Kolkata'`, `logo_url TEXT`, `allows_cancellation BOOLEAN NOT NULL DEFAULT TRUE`, `is_active BOOLEAN NOT NULL DEFAULT TRUE` | PK `(id)` | `city_id -> cities(id) ON DELETE RESTRICT`; `idx_theaters_city (city_id)` |
| `screens` | `id BIGSERIAL`, `theater_id BIGINT NOT NULL`, `name VARCHAR(100) NOT NULL`, `total_seats INT NOT NULL DEFAULT 0`, `sound_type VARCHAR(64)` | PK `(id)`; `uq_screens_th_name UNIQUE (theater_id, name)` | `total_seats >= 0`, `theater_id -> theaters(id) ON DELETE CASCADE` |
| `screen_formats` | `screen_id BIGINT NOT NULL`, `format_id BIGINT NOT NULL` | PK `(screen_id, format_id)` | `screen_id -> screens(id) ON DELETE CASCADE`, `format_id -> formats(id) ON DELETE RESTRICT` |
| `seat_categories` | `id BIGSERIAL`, `name VARCHAR(32) NOT NULL`, `default_multiplier NUMERIC(4,2) NOT NULL DEFAULT 1.00`, `display_order INT NOT NULL DEFAULT 1` | PK `(id)`; `UNIQUE(name)` | `default_multiplier > 0` |
| `seats` | `id BIGSERIAL`, `screen_id BIGINT NOT NULL`, `seat_category_id BIGINT NOT NULL`, `seat_number VARCHAR(16) NOT NULL`, `seat_row VARCHAR(8) NOT NULL`, `seat_col INT NOT NULL`, `is_active BOOLEAN NOT NULL DEFAULT TRUE` | PK `(id)`; `uq_seats_num (screen_id, seat_number)`, `uq_seats_rc (screen_id, seat_row, seat_col)`, `uq_seats_id_screen (id, screen_id)` | `seat_col > 0`, `screen_id -> screens(id) ON DELETE CASCADE`, `seat_category_id -> seat_categories(id) ON DELETE RESTRICT` |

### Key Referential & Compatibility Rules Noted
- `shows` holds `ON DELETE RESTRICT` to `movies`, `screens`, `languages`, `formats` PLUS composite FKs `fk_sh_movie_lang`, `fk_sh_movie_fmt`, and `fk_sh_screen_fmt (screen_id, format_id) -> screen_formats(screen_id, format_id) ON DELETE RESTRICT`.
- `reviews` and `bookings` reference `movies(id)` / `shows(id)` with `ON DELETE RESTRICT`.
- `show_seats` references `seats(id, screen_id)` with `ON DELETE RESTRICT`.
- Therefore hard-deleting referenced genres/languages/formats/movies/cities/screens/seats triggers SQLSTATE `23503` (mapped to `409 Conflict` with specific domain error codes).

---

## 4. Spec vs. Prompt #8 Reconciliation Notes
1. **`movie_cast` Shape (`photoUrl`):** Prompt #8 Step 2 writes `{name, role/characterName, photoUrl as per DDL}` while Step 3 states `Cast item shape exactly per the movie_cast DDL`. `V1__baseline.sql` `movie_cast` has `{id, person_name, role_type, character_name, display_order}` and zero `photo_url` column; DTOs follow the exact `movie_cast` DDL (`id`, `personName`, `roleType`, `characterName`, `displayOrder`).
2. **Third `derivedStatus` Constant:** Spec Section 6 prose states `"No upcoming shows in <City>"`; Prompt #8 specifies `NOW_SHOWING`, `COMING_SOON`, or `NO_UPCOMING_SHOWS` for `status=ALL`.
3. **Pagination Max Size:** Section 4.6 notes `size <= 24`, whereas Prompt #8 explicitly mandates `max size 50` (reject `> 50` with `400`).
4. **Admin City Disambiguation & Metadata Sort:** Public `/cities` returns `{id, name, state, isPopular}`; public `/genres`, `/languages`, `/formats` are ordered by `name` ascending.
