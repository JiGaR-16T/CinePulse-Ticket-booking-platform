# Prompt #18 — Discovery, Authentication & Showtime Selection Inspection

## 1. Existing Prompt #17 Assets Reused
- **Routing & Guards:** `frontend/src/routes/routeTable.ts`, `AppRouter.tsx`, `Guards.tsx` (`RoutePlaceholder` currently wired to all 11 customer routes covered in Prompt #18).
- **Layouts:** `CustomerLayout` (desktop two-tier sticky header + mobile header & floating pill bottom bar, city selector pill calling `openCityModal()`, search trigger, notification bell polling), `AuthLayout` (centered card wrapper).
- **Contexts & Hooks:** `AuthProvider` (`login`, `register`, `logout`, `hasRole`, `status`), `CityProvider` (`selectedCity`, `setSelectedCity`, `isCityModalOpen`, `openCityModal`, `closeCityModal`), `ToastProvider` (`showToast`), `useServerCountdown`, `useDebounce`, `useAsync`, `useBackHandler`, `useMediaQuery`.
- **UI Kit & Common:** `Button`, `IconButton`, `Input`, `PasswordInput`, `Select`, `Checkbox`, `Radio`, `Toggle`, `FormField`, `Modal`, `BottomSheet`, `Drawer`, `Tabs`, `Badge`/`StatusPill`, `Card`, `Skeleton`/`SkeletonText`, `Spinner`, `Pagination`, `EmptyState`, `ErrorState`, `Price`, `DateTimeDisplay`.
- **API Modules:** `api/auth.ts`, `api/catalog.ts`, `api/shows.ts`, `api/payments.ts` (`getPublicOffers`), `api/reviews.ts`.

## 2. Screen -> Route -> API Calls -> Components Plan

| Spec Section | Screen | Route | Required API Calls | Components & Files |
|---|---|---|---|---|
| 4.1 | Landing / Home | `/` | `GET /cities`, `GET /movies/filter?cityId=&status=NOW_SHOWING&page=0&size=8`, `GET /movies/filter?cityId=&status=COMING_SOON&page=0&size=6` | `HomePage`, `HeroCarousel`, `MovieGrid`, `MovieCard`, `PosterImage` |
| 4.2 | City Selector Modal | Overlay (`CustomerLayout`) | `GET /cities?search=` | `CitySelectorModal` (`Modal` desktop / `BottomSheet` mobile), Geolocation best-effort matcher |
| 4.3 | Customer Login | `/login` | `POST /users/login` (via `AuthProvider.login`), safe internal `next` validation | `LoginPage` |
| 4.4 | Customer Registration | `/register` | `POST /users/register`, optional auto-login or redirect `/login?registered=1` | `RegisterPage`, `PasswordStrengthMeter` |
| 4.5 | Forgot & Reset Password | `/forgot-password`, `/reset-password` | `POST /users/forgot-password`, `POST /users/reset-password` | `ForgotPasswordPage`, `ResetPasswordPage` |
| 4.6 | Movie Discovery Catalog | `/movies` | `GET /movies/filter?...&size=12` (URL-synced query params) | `MoviesCatalogPage`, `MovieGrid`, `MovieCard`, `Pagination` |
| 4.7 | Global Search Overlay | Header / `/movies?title=` | `GET /movies/filter?cityId=&title=&page=0&size=5`, `GET /theaters/city/{cityId}?search=` | `GlobalSearchOverlay` wired into `CustomerLayout` |
| 4.8 | Filters & Sorting | Inline on `/movies` | `GET /genres`, `GET /languages`, `GET /formats` + `GET /movies/filter` | `FilterSidebar` (desktop), `MobileFilterDrawer` (mobile), `FilterChips` |
| 4.9 | Movie Details & Reviews | `/movies/:id` | `GET /movies/{id}`, `GET/POST/PUT/DELETE /movies/{id}/reviews`, `GET /offers` | `MovieDetailPage`, `CastCarousel`, `TrailerModal`, `ReviewList`, `ReviewForm`, `RatingInput`, `RatingBadge`, `ChipList` |
| 4.10 | Theatres & Cinema Shows | `/cinemas`, `/cinemas/:theaterId/shows` | `GET /theaters/city/{cityId}?search=`, `GET /shows/theater/{id}/grouped?date=` | `CinemasPage`, `TheatreCard`, `CinemaShowsPage`, `DateStrip`, `ShowPill`, `startSeatSelection` |
| 4.11 | Showtime Selection | `/movies/:id/showtimes` | `GET /movies/{id}`, `GET /shows/movie/{id}/grouped?cityId=&date=&formatId=&languageId=&minPrice=&maxPrice=&cancellableOnly=` | `ShowtimesPage`, `DateStrip`, `ShowPill`, `FilterChips`, `startSeatSelection` |
