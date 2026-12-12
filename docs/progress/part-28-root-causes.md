# Prompt #28 — Root Cause Analysis (Step 1)

Inspected end-to-end across database migrations, backend services/controllers, and frontend components prior to code changes.

---

## 1. Only 2–3 Cinemas Appear per City
- **Root Cause (Data Volume):** `V100__dev_seed_data.sql` seeds 2–3 cinemas for initial cities, and `V101__dev_seed_expansion.sql` seeds at most 4 cinemas per city (`v_th_prefixes` array of 4 names: `CinePulse Grand`, `Lumina Multiplex`, `Starlight Cinemas`, `Aurora Screens`).
- **Secondary Gaps:**
  - `public.theaters` has no `facilities` column (`TEXT[]`), so rich facility filters/badges cannot be served from the database.
  - `TheaterService.listTheatersByCity` (`LIMIT 200`) does not return `facilities` or today's show count (`showsTodayCount`).
  - `CinemasPage.tsx` lacks format/facility filters and "Load more" pagination for 10–15 cinemas.

---

## 2. "Watch Trailer" Button Failure / Unavailable State
- **Root Cause (Invalid Seed URLs + Embedded Iframe Failure):**
  - `V100__dev_seed_data.sql:170` sets `movies.trailer_url` to `'https://placehold.invalid/trailers/' || trim(both '-' from v_slug)` — an unreachable `.invalid` domain.
  - `V102__custom_movies_and_posters.sql` inserts movies with `NULL` trailer URLs.
  - `MovieDetailPage.tsx` only disables the button when `trailerUrl` is falsy, and `TrailerModal.tsx` attempts to embed `https://www.youtube-nocookie.com/embed/${videoId}?autoplay=1&rel=0`, which fails or shows unavailable/connection errors for invalid/restricted videos and does not provide a direct YouTube search fallback (`https://www.youtube.com/results?search_query=...`).
  - No shared `TrailerButton` component exists across movie cards, detail page, and modals, nor is there backend normalization (`trailerWatchUrl`, `trailerSearchUrl`) or admin validation.

---

## 3. Advance Booking Covers Only 6–7 Days Instead of 15
- **Root Cause (Hard-coded 7-day Window in Both Backend and Frontend):**
  - `AppProperties.java:110` defines `@DefaultValue("7") int dateStripDays` inside `AppProperties.Booking`.
  - `ShowAutoScheduler.java:118` loops `for (int dayOffset = 1; dayOffset <= 7; dayOffset++)` — skipping today (`dayOffset = 0`) and stopping at day 7 instead of `0..14` (15 calendar days including today).
  - `frontend/src/lib/date.ts:90` hard-codes `export const DATE_STRIP_DAYS = 7`.
  - There is no public `GET /api/v1/config/booking-window` endpoint, and grouped showtime / hold endpoints do not consistently enforce the 15-day window (`[firstDate, lastDate]`) in the theatre's local timezone.

---

## 4. Only 1–2 Shows per Cinema per Day
- **Root Cause (Scheduler Slot & Run Cap):**
  - `ShowAutoScheduler.java:43-49` defines only 4 fixed `SLOT_TIMES` (`10:00`, `13:30`, `17:00`, `20:30`) and caps total created shows across the entire database at `MAX_NEW_SHOWS_PER_RUN = 250`.
  - Across 12+ cities × 4+ theatres × 2–4 screens × 7 days, the 250-show cap is exhausted before most cinemas/days are populated, leaving 0–2 shows per cinema per day.
  - It also does not distribute across Morning / Afternoon / Evening / Night / Late-Night windows with deterministic per-theatre/movie offsets, multi-format/language rotation, or peak/format pricing rules.

---

## 5. Seat Screen & Seat View (POV) Layout & Functionality
- **Root Cause (DOM Order, Fixed Footer Padding, and Non-Geometric Preview):**
  - In `SeatLayoutPage.tsx:619-647`, `SeatPovPreview` is rendered **below** the entire `<Card>` containing all seat tiers (`mt-4` + `space-y-6`), rather than as a sticky side panel on desktop (`>= 1024px`), directly beneath the screen indicator on tablet (`768–1023px`), or a compact expandable bottom-sheet card above the footer on mobile (`< 768px`).
  - `SeatPovPreview.tsx` returns `null` when no seat is hovered/selected (no default centre-row preview or preset comparison tabs Front/Centre/Back & Left/Centre/Right), renders a generic CSS rectangle instead of an SVG perspective auditorium with viewing geometry (`d`, horizontal offset angle, screen coverage angle, vertical angle, top-down view cone), and lacks `"Approximate view"` / `aria-live` updates.
  - The sticky footer (`SeatLayoutPage.tsx:653`) uses static `pb-24` (`96px`), which does not dynamically measure the footer height (`ResizeObserver`) and can overlap the bottom seat rows/legend on narrow mobile viewports (`390px`).
