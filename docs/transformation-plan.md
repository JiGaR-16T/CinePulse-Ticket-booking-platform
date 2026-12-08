# CinePulse Frontend Transformation — Phase 1 Inspection & File-Level Plan

> **Rule Compliance:** Preserves existing React + Vite + Spring Boot + PostgreSQL + Redis + Capacitor 8 architecture, authentication, RBAC, booking hold/concurrency logic, simulated `MOCK` payments, and existing movie IDs/bookings. Backend additions are strictly limited to: **(1) TMDB backend proxy + metadata caching**, **(2) persistent per-user Watchlist & Preferences**, and **(3) additive Flyway migration `V3` (`backdrop_url`, `tmdb_id`, `metadata_source`, `metadata_updated_at`, `user_watchlist`, `user_preferences`)**.

---

## 1. Existing Architecture & Findings (Observed)

### 1.1 Tech Stack & Structure
- **Frontend (`frontend/`):** React `19.3.1`, TypeScript `~6.0.3`, Vite (`@vitejs/plugin-react` `6.3.1`), Tailwind CSS v4 (`@tailwindcss/vite` `4.3.5`), `react-router-dom` `7.18.7`, `axios` `1.22.0`, `qrcode.react` `4.2.0`, `jsqr` `1.4.0`.
- **Android (`frontend/android/`):** Capacitor `8.6.2` (`com.cinepulse.app`) wrapping `frontend/dist` inside `https://localhost` WebView with `@aparajita/capacitor-secure-storage`.
- **Routing (`frontend/src/routes/routeTable.ts`):** `21` customer/auth routes + `19` admin routes = `40` active routes.
- **State & API Layer (`frontend/src/app/`, `frontend/src/api/`):** `AuthProvider` (in-memory JWT + cookie/Keystore refresh), `CityProvider`, `ToastProvider`, `PlatformProvider`, `NotificationSyncContext`; typed Axios modules (`catalog.ts`, `shows.ts`, `bookings.ts`, `payments.ts`, `reviews.ts`, `notifications.ts`, `admin*.ts`).

### 1.2 Root Cause of Missing Posters & Fictional Catalog
- In [V100__dev_seed_data.sql](file:///c:/Users/ankus/CinePulse/backend/src/main/resources/db/migration/dev/V100__dev_seed_data.sql#L100-L172), all `24` seeded movies (`Orbit Nine`, `Paper Lanterns of Kochi`, `Red Tram to Ballard Pier`, etc.) insert:
  - `poster_url = 'https://placehold.invalid/posters/<slug>.svg'`
  - `trailer_url = 'https://placehold.invalid/trailers/<slug>'`
- Because `.invalid` never resolves, `<img>` inside [PosterImage.tsx](file:///c:/Users/ankus/CinePulse/frontend/src/features/discovery/PosterImage.tsx) triggers `onError`, falling back to the gradient + initials (`ON`, `PL`, `RT`).
- [Movie.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/catalog/Movie.java) currently has no `backdrop_url`, `tmdb_id`, `metadata_source`, or `metadata_updated_at` columns.

### 1.3 Existing Bugs, Dead/Missing Features & UI Gaps
1. **Theme Control:** Header has a bare sun/moon toggle (`light` / `dark` only); lacks the 8-theme dropdown with swatches, checkmarks, WCAG AA contrast verification, and per-user DB persistence.
2. **Movie Cards & Discovery (`/`, `/movies`):** Cards lack hover backdrop crossfade, quick-view modal, inline trailer preview, animated watchlist bookmark, and differentiated Now Showing / Coming Soon / Ended badges; `/movies` has no hero or compact responsive multi-column poster grid.
3. **Booking & Ticket:** Checkout lacks a persistent visual stepper (`Movie -> Cinema -> Date -> Showtime -> Seats -> Food -> Offer -> Review -> Mock Payment -> Confirmation -> Ticket`); `DigitalTicketStub.tsx` lacks poster-derived gradient, PNG/PDF export, and explicit `"Demo ticket. Mock payment. QR is not a valid admission credential."` notice.
4. **Navigation & Pages:** Missing dedicated `/coming-soon`, `/events`, `/food`, and `/watchlist` / user dashboard tabs (saved, recently viewed, preferences).
5. **External Credentials Needed:**
   - **TMDB API (`TMDB_READ_ACCESS_TOKEN` or `TMDB_API_KEY`):** Not yet configured in `application.yml` or `infra/.env.example`. Required for live TMDB proxy, real posters/backdrops, cast photos, and YouTube trailers.
   - **Optional Cinema Geo (`GOOGLE_PLACES_API_KEY` or OpenStreetMap Nominatim):** Needed only for external cinema photos/coordinates beyond admin-configured theatres.

---

## 2. File-Level Implementation Plan (Phases 2–8)

### Phase 2 — Design Foundation (8 Themes, Typography, Global Nav)
- **`frontend/index.html` & `frontend/src/styles/tokens.css` & `frontend/src/styles/index.css`:**
  - Add `Plus Jakarta Sans` + `Outfit` / `Inter` font scale; define 8 full CSS variable themes (`midnight-cinema` [default], `cinema-red`, `electric-purple`, `ocean-blue`, `emerald-night`, `sunset-glow`, `pure-light`, `royal-gold`) affecting all surfaces, seat maps, charts, tables, and tickets, plus light/dark mode toggle and `prefers-reduced-motion`.
  - Add inline `<script>` in `index.html` reading `cinepulse.theme` from `localStorage` before first paint (zero flash of wrong theme).
- **`frontend/src/app/ThemeProvider.tsx` & `frontend/src/components/ui/ThemeSelector.tsx`:**
  - Dropdown with color swatch previews, active checkmark, keyboard navigation, `localStorage` guest persistence, and sync to `/api/v1/users/me/preferences` when authenticated.
- **`frontend/src/layouts/CustomerLayout.tsx` & `frontend/src/features/discovery/GlobalSearchOverlay.tsx`:**
  - Sticky blurred header, nav links (`Home`, `Movies`, `Coming Soon`, `Cinemas`, `Offers`, `Events`, `Food & Drinks`, `My Bookings`, `Admin` [admin-only]), ThemeSelector dropdown, grouped autocomplete search (Movies with poster thumbnails, Cinemas, Demo Events/Food, Trending & Recent searches).

### Phase 3 — Data & Posters Pipeline (TMDB Backend Proxy + Seed Migration)
- **`backend/src/main/resources/db/migration/common/V3__movie_enrichment_watchlist_preferences.sql`:**
  - `ALTER TABLE movies ADD COLUMN backdrop_url TEXT, ADD COLUMN tmdb_id BIGINT, ADD COLUMN metadata_source VARCHAR(32) DEFAULT 'ADMIN', ADD COLUMN metadata_updated_at TIMESTAMPTZ;`
  - Create `user_watchlist (user_id, movie_id, created_at)` and `user_preferences (user_id, theme_id, preferred_genres, preferred_languages, updated_at)` with least-privilege `cinepulse_app` grants.
- **`backend/src/main/java/com/cinepulse/tmdb/` (`TmdbProperties.java`, `TmdbClient.java`, `TmdbProxyController.java`, `TmdbSyncService.java`):**
  - Server-side proxy (`GET /api/v1/tmdb/movies/{category}`, `GET /api/v1/tmdb/search`, `GET /api/v1/tmdb/movie/{tmdbId}`) + admin enrich/sync endpoint (`POST /api/v1/admin/tmdb/sync`) with Redis/in-memory caching, strict fallback when `TMDB_READ_ACCESS_TOKEN` is unset, and existing movie ID/booking preservation.
- **`backend/src/main/resources/application.yml` & `infra/.env.example`:**
  - Add `TMDB_READ_ACCESS_TOKEN=` and `TMDB_API_KEY=` placeholders + setup instructions.
- **`frontend/src/features/discovery/PosterImage.tsx` & `frontend/src/components/common/TmdbAttribution.tsx`:**
  - Consistent `2:3` poster ratio, `srcset` for TMDB `w342`/`w500`/`w780`, lazy loading, skeleton shimmer, and gradient+title fallback *only* on `onError`, plus required TMDB attribution notice in footer/about.

### Phase 4 — Customer Pages Redesign
- **`frontend/src/pages/customer/HomePage.tsx`:** Full-width Midnight Cinema hero carousel (backdrop + gradients + trailer/book CTAs + swipe/dots), overlapping `"Trending This Week"` strip, `"Now Showing"`, `"Coming Soon"` (live countdowns + Remind Me), language rows, curated `"Editorial pick"` collage with vertical rotated titles, mood discovery, cinema/offer/demo F&B & Events highlights.
- **`frontend/src/features/discovery/MovieCard.tsx` + QuickViewModal:** Poster zoom + backdrop crossfade on hover (tap equivalents on mobile), overlay metadata, animated bookmark toggle, trailer button, status badges (`Now Showing` / `Coming Soon` / `Ended`).
- **`frontend/src/pages/customer/MoviesCatalogPage.tsx` & `ComingSoonPage.tsx` (`/coming-soon`):** Compact responsive grid (2 cols mobile -> 5–6 cols wide), skeletons, filter chip bar, mobile filter drawer, pagination.
- **`frontend/src/pages/customer/MovieDetailPage.tsx`:** Backdrop hero, cast row with circular photos, director, YouTube trailer modal (muted/no autoplay), share & watchlist icons, related movies, and real showtime picker.
- **`frontend/src/pages/customer/CinemasPage.tsx`, `OffersPage.tsx`, `FoodPage.tsx` (`/food`), `EventsPage.tsx` (`/events`):** Cinema compare (2–3 cinemas) + list/map toggle; Offers details modal + apply-at-checkout; clearly labelled `"CinePulse Demo Catalogue"` Food & Beverages cart; clearly labelled Demo Events listing.

### Phase 5 — Booking Experience Redesign
- **`frontend/src/features/booking/BookingStepper.tsx`:** Visible progress stepper across `Movie -> Cinema -> Date -> Showtime -> Seats -> Food -> Offer -> Review -> Mock Payment -> Confirmation -> Ticket`.
- **`frontend/src/pages/customer/SeatLayoutPage.tsx` & `SeatCanvas.tsx`:** Curved glowing cinema screen, category colors, hover/focus seat tooltip, full accessible legend (`Available`, `Selected`, `Booked`, `Held`, `Blocked`, `Accessible`), mobile pinch/scroll + `>= 44px` touch targets, sticky summary bar with hold countdown.
- **`frontend/src/features/booking/DigitalTicketStub.tsx` & `TicketPage.tsx`:** Perforated ticket card with poster-derived gradient, distinct Confirmed/Pending/Cancelled/Failed states, Print / Share / PNG-PDF Download actions, and prominent `"Demo ticket. Mock payment. QR is not a valid admission credential."` disclaimer.

### Phase 6 — Admin Redesign
- **`frontend/src/layouts/AdminLayout.tsx` & `frontend/src/pages/admin/AdminDashboardPage.tsx`:** Collapsible sidebar, KPI cards, real DB charts (bookings over time, simulated payment value, top movies, city/cinema split, status distribution), `"Simulated"` payment labels, and responsive tables across all `19` admin routes.

### Phase 7 — Advanced Features
- **`backend/.../user/UserPreferenceController.java` & `WatchlistController.java` + `frontend/src/pages/customer/ProfilePage.tsx`:** Persistent Watchlist, Recently Viewed, Preferred Genres/Languages, Theme preference sync, Release Calendar reminders, and mood discovery.

### Phase 8 — Verification & Final Report
- Contrast audit (WCAG AA) across all `8` themes, responsive verification (`360px`–`1440px`), `npm run lint`, `npx tsc --noEmit`, `npm run test -- --run`, `npm run build`, backend `mvnw clean verify`, full Playwright E2E booking run-through, and `/docs/transformation-final-report.md` with honest `COMPLETED / PARTIALLY COMPLETED / NOT COMPLETED / BLOCKED` status per requirement.

---

## 3. Credentials Required From You
Before Phase 3 (live TMDB data & posters) can be tested against real movies:
- **`TMDB_READ_ACCESS_TOKEN`** (recommended, Bearer token) or **`TMDB_API_KEY`** from [themoviedb.org/settings/api](https://www.themoviedb.org/settings/api).
- *(Optional)* **`GOOGLE_PLACES_API_KEY`** if you want Google Places cinema photos; otherwise OpenStreetMap Nominatim (no key required) can be used for public cinema coordinates.

Please review this plan and confirm if you approve proceeding to **Phase 2: Design Foundation (tokens, 8 themes, header/nav, UI kit)** (and share your `TMDB_READ_ACCESS_TOKEN` whenever ready for Phase 3).
