# CinePulse Complete UI/UX Redesign Plan (Frontend-Only)

> **Scope & Hard Rules:** Frontend UI/UX redesign inside `frontend/` ONLY (`React 19 + TypeScript + Tailwind CSS v4 + Capacitor 8`). Backend APIs, PostgreSQL schema, Spring Security, RBAC, simulated `MOCK` payments, and existing test/data-testid contracts remain **100% unchanged**.

---

## 1. BookMyShow UX Patterns Summary (from `C:\Users\ankus\BookMyShow_UIUX_Research`)

Based on the `39` verified screenshots and `9` research reports in [BookMyShow_UIUX_Research](file:///C:/Users/ankus/BookMyShow_UIUX_Research/final_research_report.md):

- **Homepage & Navigation (`02_Homepage`):**
  - Clean light surface (`#FFFFFF` / `#F2F5F9` cards), bold hero header (`It All Starts Here!`) with inline city trigger (`Mumbai >`), top horizontal category shortcuts that morph into compact pills on scroll, and a floating glassmorphic bottom navigation pill on mobile that auto-hides on downward scroll.
  - **Drop-Off Recovery:** `"Pick Up Where You Left Off"` card right at top-of-feed showing movie poster, format, cinema, date, showtime, and one-tap `"Resume booking"` CTA.
- **City Selection (`05_city_selection.png`, `06_city_search_empty.png`):**
  - Live search input, `Auto Detect` / GPS option, 4-column illustrated Popular Cities grid with active dot indicator, A–Z secondary list, and illustrated empty state.
- **Global Search & Filters (`07`–`09`, `03_Movies/02`):**
  - Empty state shows a 2-column `"Trending Now"` grid + `"Recommended For You"` rail (zero blank screens); zero-result state renders a friendly illustration + `"Popular/Trending Results"` fallback; Filters use grouped sections (`Release Type`, `Languages`, `Genres`) with `Reset All` + sticky `Apply`.
- **Movie Details (`03_Movies/04`–`06`):**
  - Media banner with `"Trailers (N)"` play pill, rating (`8.3/10`) + vote count, format/language chips, expandable synopsis, social proof / trending strip, horizontal offers strip, clickable review highlight tags (`#GreatActing`), audience summary card, crew carousel, and a sticky bottom `"Book tickets"` CTA.
- **Cinemas & Showtimes (`04_Cinemas_And_Showtimes`):**
  - 7-day horizontal date strip (crimson active tile, dimmed unavailable dates), `Sort by` + `Special Formats` + `Cancellable` + price-band filter pills, theatre brand badge, `(i)` Cinema Info bottom sheet (location, address, `M-Ticket` / `Wheelchair` / `Parking` / `Food Court` icons), explicit `"Cancellation available"` / `"Non-cancellable"` label, green-left-accented showtime buttons with format/subtitle tags, and a `"Browse by Cinemas"` map/list entry.
- **Seat Selection & Booking Funnel (`05_Booking_Flow`):**
  - `"How many seats?"` bottom sheet with `1–10` selector + per-tier price & availability summary -> Seat Map with inline showtime switcher at top, sticky left row-letter rail (`Q..D`), distinct `Available` (`#1FAD3E` outline), `Selected` (solid green), `Sold` (`#E5E5E5`), `Bestseller` (amber), and `Wheelchair` states, perspective screen bar, and sticky `"Pay ₹..."` bar.
- **Offers, Profile & Support (`06`–`10`):**
  - Tabbed Offers directory (`Search by bank/code`), grouped Profile Hub (`#EDF0F4` backdrop + white rounded cards) with `Account & Settings` (`M-Ticket` vs `Box Office Pickup` radio, WhatsApp opt-in), `Notifications` inbox with unread dot + `"Mark all as read"`, and structured `Help Centre` topic cards.

---

## 2. Existing CinePulse Codebase Audit (`frontend/`)

- **Tech Stack:** React `19.3.1`, TypeScript `~6.0.3`, Vite (`@vitejs/plugin-react` `6.3.1`), Tailwind CSS v4 (`@tailwindcss/vite` `4.3.5` in `src/styles/tokens.css`), `react-router-dom` `7.18.7`, `axios` `1.22.0`, `qrcode.react` `4.2.0`, `jsqr` `1.4.0`.
- **Android Build:** Capacitor `8.6.2` (`com.cinepulse.app`, `https://localhost` WebView in `capacitor.config.ts`) wrapping the exact React SPA (`dist/`) with `@capacitor/app`, `@capacitor/status-bar`, and `@aparajita/capacitor-secure-storage` `8.0.1` for Android Keystore refresh tokens.
- **State & API Layer:**
  - Contexts: `AuthProvider` (in-memory JWT + cookie/Keystore refresh), `CityProvider`, `ToastProvider`, `PlatformProvider` (`web` vs `android`), `NotificationSyncContext`.
  - Storage helpers: `checkoutDraftStore.ts`, `guestSeatSelection.ts`.
  - Typed API modules (`src/api/`): `auth`, `mobileAuth`, `catalog`, `shows`, `bookings`, `payments`, `reviews`, `notifications`, `adminCatalog`, `adminOperations`, `adminAnalytics`.
- **Current Visual & UX Gaps Identified:**
  1. **Outdated Utility-Card Look (`HomePage`, `MoviesCatalogPage`, `CinemasPage`):** Flat `#F5F5F5` canvas, plain slate `#333545` header using text `"Search"` instead of crisp SVG icons, cramped hero banner with no active-hold `"Resume Booking"` recovery card, and plain text-heavy mobile bottom bar (`bg-slate-header` rectangle instead of a modern translucent pill).
  2. **Search & Discovery Friction:** `GlobalSearchOverlay` lacks a 2-column `"Trending Now"` grid on open and fallback recommendations on 0 results; `MoviesCatalogPage` lacks quick-filter pill ergonomics + mobile sticky `"Browse by Cinemas"` FAB; `PosterImage` uses basic fallback without cinematic gradient overlays/badges.
  3. **Movie Detail & Showtimes:** `MovieDetailPage` lacks the prominent trailer overlay pill, review sentiment tag breakdown, sticky mobile `"Book tickets"` footer, and inline offers strip polish; `ShowtimesPage` & `TheatreCard` can surface cancellation policy, venue `(i)` facilities sheet, and availability color coding much more clearly.
  4. **Seat Selection & Checkout:** `SeatLayoutPage` lacks an inline sibling-showtime switcher or sticky left row-label rail during horizontal pan; `CheckoutPage` / `PaymentPage` / `DigitalTicketStub` need tighter visual hierarchy, clearer simulated-payment trust framing, and a pass-like perforated ticket card.
  5. **Offers, F&B, Events, Profile:** `ProfilePage` mixes dense forms instead of a clean grouped hub linking Bookings, Offers, Notifications, Help, and Preferences; `OffersPage` lacks category tabs + search; **F&B** and **Events** discovery previews are absent (can be surfaced clearly as labelled **Demo data / Coming soon** sections per Rule 6 without breaking any backend API!).
  6. **Admin Panel (`19` pages):** Functional `AdminLayout` + `AdminDataTable` exist, but look like basic white forms/tables: lacks a top utility bar (quick module search, unread/system status pill, operator badge), compact SVG icons in the sidebar, richer KPI sparklines/cards on `AdminDashboardPage`, polished mobile card-list fallbacks on tables, and clear labelled **Demo / Not Connected** preview modules for upcoming F&B & Events catalog management (Rule 6).

---

## 3. Complete Page Inventory & Gap Matrix

### Customer & Auth (`21` Existing Routes Preserved)
| Route | Page | Current State -> Redesign Upgrade |
| --- | --- | --- |
| `/` | `HomePage` | Add active-HOLD `"Resume Booking"` card, cinematic hero carousel with backdrop gradient + trailer/book CTAs, horizontal quick-category chips (`Now Showing`, `Coming Soon`, `Cinemas`, `Offers`, `Events (Demo)`, `F&B (Demo)`), polished 2-col/carousel movie rails, plus clearly labelled **Demo data** Events & F&B preview rails. |
| `/movies` | `MoviesCatalogPage` | Sticky quick-filter pill bar, cleaner FilterSidebar + mobile filter sheet, 2-col mobile / 4-col desktop poster grid with rating pills, floating `"Browse by Cinemas"` pill. |
| `/movies/:id` | `MovieDetailPage` | Cinematic blurred/gradient backdrop hero, `"Watch Trailer"` pill, rating + votes + format/language chips, clickable review highlight summary tags, offers strip, Cast carousel, AD/CC badge, sticky mobile `"Book tickets"` CTA. |
| `/movies/:id/showtimes` | `ShowtimesPage` | Redesigned 7-day `DateStrip`, `Sort / Format / Price` filter pills, upgraded `TheatreCard` with venue `(i)` facilities sheet, cancellation policy badge, color-coded `ShowPill`, and legend bar. |
| `/cinemas` | `CinemasPage` | Search bar + city filter, facility tags (`M-Ticket`, `Parking`, `Wheelchair`), favourite toggle (local preference), cleaner venue cards. |
| `/cinemas/:theaterId/shows` | `CinemaShowsPage` | Venue header card with address/facilities + 7-day `DateStrip` + grouped movie showtime cards. |
| `/shows/:showId/seats` | `SeatLayoutPage` | Compact top bar + editable ticket-count pill + inline showtime context, sticky row-letter rail, enhanced `SeatCanvas` (`Available`, `Selected`, `Hold`, `Booked`, `Wheelchair`), perspective screen glow, sticky `"Proceed / Pay"` bar. |
| `/checkout/:bookingId` | `CheckoutPage` | 2-column desktop / stacked mobile layout: hold countdown banner, itemized seat & tier breakdown, inline `VenueTermsModal` summary + `CouponBox` + F&B demo add-on notice (clearly labelled `"Demo / Coming soon"`), sticky Pay CTA. |
| `/payment/:bookingId` | `PaymentPage` | Clean simulated payment-method tabs (`UPI`, `Card`, `NetBanking`, `Wallet` — clearly labelled `SIMULATED / MOCK`), outcome simulator controls preserved cleanly for demo. |
| `/bookings/:bookingId/confirmation` | `BookingConfirmationPage` | Celebratory confirmation state, summary card, WhatsApp status card (`WhatsAppConfirmationCard`), direct `"View Digital Ticket"` CTA. |
| `/bookings/:bookingId/ticket` | `TicketPage` | Perforated pass-style `DigitalTicketStub` with crisp QR code, venue/screen/seat badges, M-Ticket vs Box Office Pickup visual distinction, print/share polish. |
| `/bookings` & `/bookings/:bookingId` | `BookingsHistoryPage`, `BookingDetailPage` | Segmented tabs (`Upcoming`, `Past`, `Cancelled/Failed`), status pills, refund ledger timeline, self-service cancel modal. |
| `/profile` | `ProfilePage` | Clean grouped hub header + quick links + `M-Ticket`/`Box Office` & WhatsApp E.164 opt-in preferences + password section. |
| `/offers` | `OffersPage` | Category tabs (`All`, `Percentage`, `Flat Discount`), live search bar, coupon cards with one-tap copy & toast feedback. |
| `/notifications` | `NotificationsPage` | Tabbed inbox (`In-App`, `All`), unread dot indicator, `"Mark all as read"`, structured notification cards. |
| `/help` | `HelpPage` | Searchable FAQ topics grid, booking/cancellation/refund quick cards, support guidance. |
| `/login`, `/register`, `/forgot-password`, `/reset-password` | Auth Pages | Modern split/centered `AuthLayout` card with clear validation, password visibility toggle, zero layout shift. |

### Admin (`19` Existing Routes + Sidebar Shell Preserved)
| Group | Routes | Redesign Upgrade |
| --- | --- | --- |
| **Shell & Overview** | `AdminLayout`, `/admin/login`, `/admin/dashboard` | Collapsible desktop sidebar with SVG icons, sticky top utility bar (quick module jump/search, operator role badge, alerts link), denser KPI stat cards with trend visuals, SVG revenue/occupancy charts + accessible data tables, recent activity summary. |
| **Catalog (`6` modules)** | `/admin/cities`, `/admin/metadata`, `/admin/movies`, `/admin/theaters`, `/admin/screens`, `/admin/seats` | Unified `AdminToolbar` (search + filter pills + primary CTA), polished `AdminDataTable` (sticky header, zebra/hover states, mobile card fallback inside container), enhanced `AdminSeatsPage` visual seat-category editor. |
| **Operations (`3` modules)** | `/admin/shows`, `/admin/bookings`, `/admin/tickets/validate` | Timeline/table view for Shows + batch cancel progress/retry UI, Booking detail drawer + override-cancel, high-contrast QR camera + manual desk verification console. |
| **Sales & Monitoring (`9` modules)** | `/admin/payments`, `/admin/refunds`, `/admin/coupons`, `/admin/reviews`, `/admin/users`, `/admin/audit-logs`, `/admin/reports`, `/admin/notifications` | Clear `MOCK` / `TEST` badges, retry confirmation UX, JSON diff/details drawer in Audit Logs, CSV export toolbar in Reports, 5-metric delivery monitor in Notifications, plus **clearly labelled `"Demo / Not Connected"`** preview tabs/sections for F&B & Events management inside Admin so Rule 6 is honored without touching backend APIs. |

---

## 4. Original CinePulse Design System Proposal (Phase 1)

- **Color Palette (Original CinePulse Brand — avoiding BMS exact `#DC354B` / `#EB4E62`):**
  - **Brand Primary (CinePulse Coral-Ruby):** `#E11D48` (hover `#BE123C`, soft tint `#FFF1F2`)
  - **Brand Dark Slate (Header / Hero / Admin Sidebar):** `#0F172A` (elevated `#1E293B`, border `#334155`)
  - **Light Surfaces:** Canvas `#F8FAFC`, Card `#FFFFFF`, Subtle `#F1F5F9`, Border `#E2E8F0`
  - **Optional Dark Theme Support (`data-theme="dark"`):** `#0B1120` canvas, `#111827` surface, `#1F2937` border (useful for Movie Hero / STREAM-style showcases & Admin preference)
  - **Semantics:** Seat Available `#16A34A`, Filling Fast `#D97706`, Held `#64748B`, Selected `#15803D`, Booked `#CBD5E1`; Status Success/Warning/Danger/Info tokens with WCAG AA contrast.
- **Typography & Spacing:** `Plus Jakarta Sans` / `Inter` stack, `16px` (`1rem`) mobile horizontal gutter, `44px–48px` minimum interactive touch targets, consistent radii (`rounded-xl` `12px` cards, `rounded-2xl` `16px` hero/sheets, `rounded-full` pills).
- **Motion:** Purposeful `150ms–200ms` `cubic-bezier(0.2, 0.8, 0.2, 1)` transitions for sheets, drawers, tabs, and seat selection (`motion-reduce:transition-none`).
- **Reusable Component Upgrades (`src/components/ui/`, `src/components/common/`, `src/features/`):**
  - New `AppIcon` (`lucide-style` lightweight inline SVG icon set — zero extra runtime bundle bloat), `ThemeToggle`, `ToastContainer` polish, `EmptyState` / `ErrorState` / `Skeleton` variants, `BottomNavBar` (mobile floating pill with auto-hide option), `DemoBadge` (`"Demo data"` / `"Coming soon"`), `CinemaInfoSheet`, `AdminStatCard`, and responsive `AdminDataTable` (table on `md+`, stacked cards on `< 768px`).

---

## 5. Implementation Order (Phases 1–5)

1. **Phase 1 — Design System & Core UI Kit (`tokens.css`, `ui/`, `common/`, `AppIcon`):** Update CSS tokens, typography/radii, `Button`, `Badge`, `Card`, `Input`, `Select`, `Tabs`, `Modal`, `Drawer`, `BottomSheet`, `Skeleton`, `EmptyState`, `ErrorState`, `DemoBadge`.
2. **Phase 2 — Customer Application:**
   - `CustomerLayout` (desktop 2-tier header with SVG icons + mobile floating bottom pill) & `CitySelectorModal` & `GlobalSearchOverlay`
   - `HomePage` & `MoviesCatalogPage` & `MovieDetailPage`
   - `CinemasPage`, `CinemaShowsPage`, `ShowtimesPage`, `SeatLayoutPage`
   - `CheckoutPage`, `PaymentPage`, `BookingConfirmationPage`, `TicketPage`, `BookingsHistoryPage`, `BookingDetailPage`
   - `OffersPage`, `ProfilePage`, `NotificationsPage`, `HelpPage`, `AuthLayout` + Auth pages
3. **Phase 3 — Admin Application:**
   - `AdminLayout` (sidebar with icons, top utility bar with module quick-jump, notifications link, role badge)
   - `AdminDataTable` (mobile card view + desktop table), `AdminToolbar`, `AdminFormDialog`, `StatusBadge`
   - `AdminDashboardPage` + all `18` operational/catalog/monitoring modules + clearly labelled Demo F&B/Events preview.
4. **Phase 4 — Responsiveness Audit:** Verify `360px`, `390px`, `768px`, `1024px`, `1440px` across customer, admin, and Capacitor Android (`safe-top` / `safe-bottom`, zero horizontal overflow).
5. **Phase 5 — Verification & Final Report:** Run `npm run lint`, `npx tsc --noEmit`, `npm run test -- --run`, `npm run build`, `npm run gen:types-check`, Playwright E2E + visual browser walkthrough screenshots at all widths, compare UX parity with `C:\Users\ankus\BookMyShow_UIUX_Research`, and save `/docs/redesign-final-report.md`.
