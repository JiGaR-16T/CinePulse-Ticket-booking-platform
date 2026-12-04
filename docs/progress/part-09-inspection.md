# CinePulse Prompt #9 — Show Domain Inspection & DDL Verification

## 1. Existing Show, Pricing & Catalog Inventory
- **`com.cinepulse.show` (Prompt #6 stubs only — zero controllers/services):**
  - Entities: `Show` (`public.shows`), `ShowSeat` (`public.show_seats`), `ShowStatus` (`SCHEDULED | CANCELLED | COMPLETED`), `ShowSeatStatus` (`AVAILABLE | HOLD | BOOKED`).
  - Repositories: `ShowRepository`, `ShowSeatRepository` (`JpaRepository` without custom queries).
- **`com.cinepulse.pricing`:**
  - `package-info.java` only (no classes yet).
- **`com.cinepulse.catalog` (Prompt #8 complete):**
  - Entities/Repositories available for show validation & seat initialization: `Movie`, `MovieRepository`, `MovieLanguageRepository`, `MovieFormatRepository`, `LanguageRepository`, `FormatRepository`, `CityRepository`, `Theater`, `TheaterRepository`, `Screen`, `ScreenRepository`, `ScreenFormatRepository`, `SeatCategory`, `SeatCategoryRepository`, `Seat`, `SeatRepository`, `CatalogCacheService`.
- **Shared Infrastructure:**
  - `GlobalExceptionHandler`: maps `23P01` currently to `"SCHEDULE_CONFLICT"` (needs update to `"SHOW_OVERLAP"` per Prompt #9 Step 2.1), `GoneException` (`410 Gone`), `ConflictException` (`409`), `BadRequestException` (`400`), `NotFoundException` (`404`).
  - `SecurityConfig`: `GET /api/v1/shows/**` is already `permitAll()`, `/api/v1/admin/**` requires `hasRole("ADMIN")`, and `JwtAuthenticationFilter` populates `AuthenticatedUser` on valid Bearer tokens even on public routes while returning `401` on invalid/expired/revoked Bearer tokens.
- **Known Baseline Test Status:**
  - Frontend lint, unit test (`1/1`), and build pass.
  - Backend Surefire passes (`37/37`); Failsafe reports `91/92` with 1 pre-existing Prompt #7 timing failure in `JwtInvalidationAndAdminUsersIT:317` (`[200, 401]` vs `[200, 409]`).

---

## 2. Exact DDL Column, Constraint & Privilege Facts (`V1__baseline.sql`)

### Table `shows` (`V1__baseline.sql` Lines 190–211, 457–458)
| Column | SQL Type & Constraints | Notes |
|---|---|---|
| `id` | `BIGSERIAL PRIMARY KEY` | Sequence `shows_id_seq` granted to `cinepulse_app` |
| `movie_id` | `BIGINT NOT NULL REFERENCES movies(id) ON DELETE RESTRICT ON UPDATE CASCADE` | Indexed in `idx_shows_movie_start (movie_id, start_at)` |
| `screen_id` | `BIGINT NOT NULL REFERENCES screens(id) ON DELETE RESTRICT ON UPDATE CASCADE` | Indexed in `idx_shows_screen_start (screen_id, start_at)` |
| `language_id` | `BIGINT NOT NULL REFERENCES languages(id) ON DELETE RESTRICT ON UPDATE CASCADE` | Supported movie language checked via `fk_sh_movie_lang` |
| `format_id` | `BIGINT NOT NULL REFERENCES formats(id) ON DELETE RESTRICT ON UPDATE CASCADE` | Movie & screen format checked via `fk_sh_movie_fmt`, `fk_sh_screen_fmt` |
| `start_at` | `TIMESTAMPTZ NOT NULL` | Stored in UTC; compared per theatre timezone via `start_at AT TIME ZONE t.timezone` |
| `end_at` | `TIMESTAMPTZ NOT NULL` | `start_at + movie.duration_minutes`; `chk_shows_times`: `end_at > start_at` |
| `buffer_minutes` | `INT NOT NULL DEFAULT 20 CHECK (buffer_minutes >= 0)` | Approved app range: `0..180`, default `20` |
| `cleaning_end_at` | `TIMESTAMPTZ NOT NULL` | `end_at + buffer_minutes`; `chk_shows_times`: `cleaning_end_at >= end_at` |
| `base_price` | `NUMERIC(10,2) NOT NULL CHECK (base_price >= 0)` | App requires `basePrice > 0` with scale `<= 2` |
| `status` | `VARCHAR(16) NOT NULL DEFAULT 'SCHEDULED' CHECK (status IN ('SCHEDULED', 'CANCELLED', 'COMPLETED'))` | Exclusion constraint `excl_shows_screen_no_overlap` (`EXCLUDE USING gist (screen_id WITH =, tstzrange(start_at, cleaning_end_at, '[)') WITH &&) WHERE (status <> 'CANCELLED')`) prevents overlaps |

**Composite & Unique Constraints on `shows`:**
- `uq_shows_id_screen UNIQUE (id, screen_id)`
- `fk_sh_movie_lang FOREIGN KEY (movie_id, language_id) REFERENCES movie_languages(movie_id, language_id)`
- `fk_sh_movie_fmt FOREIGN KEY (movie_id, format_id) REFERENCES movie_formats(movie_id, format_id)`
- `fk_sh_screen_fmt FOREIGN KEY (screen_id, format_id) REFERENCES screen_formats(screen_id, format_id)`
- `excl_shows_screen_no_overlap` (`SQLSTATE 23P01`)

### Table `show_seats` (`V1__baseline.sql` Lines 214–232, 459–460, 528–529, 1204–1257)
| Column | SQL Type & Constraints | Notes |
|---|---|---|
| `id` | `BIGSERIAL PRIMARY KEY` | Group A with column-level `UPDATE` |
| `show_id` | `BIGINT NOT NULL` | Composite FK `fk_ss_show_screen (show_id, screen_id) -> shows(id, screen_id) ON DELETE CASCADE` |
| `seat_id` | `BIGINT NOT NULL` | Composite FK `fk_ss_seat_screen (seat_id, screen_id) -> seats(id, screen_id) ON DELETE RESTRICT` |
| `screen_id` | `BIGINT NOT NULL` | Copied identically from `shows.screen_id` / `seats.screen_id`; `uq_show_seats UNIQUE (show_id, seat_id)` |
| `price` | `NUMERIC(10,2) NOT NULL CHECK (price >= 0)` | **Frozen snapshot** written at show creation (`basePrice * seat_categories.default_multiplier`, `HALF_UP` scale 2). Excluded from `cinepulse_app` `UPDATE` grants and blocked by `fn_enforce_show_seat_lifecycle()` |
| `status` | `VARCHAR(16) NOT NULL DEFAULT 'AVAILABLE' CHECK (status IN ('AVAILABLE', 'HOLD', 'BOOKED'))` | `BEFORE INSERT OR UPDATE` trigger requires `AVAILABLE` on `INSERT` |
| `held_by_user_id` | `BIGINT REFERENCES users(id) ON DELETE RESTRICT ON UPDATE CASCADE` | Must be `NULL` when `AVAILABLE` or `BOOKED`, non-null when `HOLD` (`chk_ss_hold_fields`) |
| `hold_expires_at` | `TIMESTAMPTZ` | Must be `NULL` when `AVAILABLE` or `BOOKED`, non-null when `HOLD`; indexed in `idx_ss_hold_exp` |
| `version` | `BIGINT NOT NULL DEFAULT 0` | Optimistic lock version |

### Tier Price & Category Storage (`seat_categories` & `seats`, Lines 168–187)
- `seat_categories`: `(id, name VARCHAR(32) UNIQUE, default_multiplier NUMERIC(4,2) CHECK (>0), display_order INT)`.
- `seats`: `(id, screen_id, seat_category_id, seat_number, seat_row, seat_col, is_active)`.
- Only seats with `is_active = TRUE` are materialized into `show_seats` at show creation.
- Every seat's frozen `show_seats.price` equals `basePrice.multiply(defaultMultiplier).setScale(2, RoundingMode.HALF_UP)`. Subsequent admin updates to `seat_categories.default_multiplier` never alter existing `show_seats.price`. Public `tierPriceSummary[]` and `SeatLayoutDto.tiers[]` aggregate directly from stored `show_seats.price` (`MIN`/`MAX`), never recomputed from `base_price * default_multiplier`.
