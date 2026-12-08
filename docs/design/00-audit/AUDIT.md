# CinePulse Phase 0 UI Audit (`docs/design/00-audit/`)

**Captured:** 2026-12-08 at `1440x900` (desktop) and `390x844` (mobile) against local E2E stack (`MOCK` mode, `V100`–`V102` seed).

## Captured Pages
- `01-home-desktop-1440.png`, `01-home-mobile-390.png`
- `02-movies-desktop-1440.png`, `02-movies-mobile-390.png`
- `03-movie-detail-desktop-1440.png`, `03-movie-detail-mobile-390.png`
- `04-showtimes-desktop-1440.png`, `04-showtimes-mobile-390.png`
- `05-cinemas-desktop-1440.png`, `05-cinemas-mobile-390.png`
- `06-offers-desktop-1440.png`, `06-offers-mobile-390.png`
- `07-login-desktop-1440.png`, `07-login-mobile-390.png`
- `08-register-desktop-1440.png`, `08-register-mobile-390.png`
- `09-admin-login-desktop-1440.png`, `09-admin-login-mobile-390.png`

## Honest Audit Findings
1. **No Real Movie Posters or Backdrops:** Seeded movies use `https://placehold.invalid/posters/...`, so every movie card, hero banner, and detail view falls back to gradient + 2-letter initials tiles (e.g., `ON`, `PL`, `RT`) with `DEMO` pills.
2. **Low Data Density & Fictional Seed Scope:** Only 22 fictional movies across a small set of theatres/cities are present; cast photos and backdrops are missing.
3. **Hero & Card Visual Hierarchy:** While functional, cards lack real photography, rich backdrop immersion, and motion polish compared to the reference screenshots uploaded by the owner.
4. **Registration Form Missing Compulsory WhatsApp Number:** `/register` currently collects Name, Email, Phone (optional), and Password without a compulsory E.164 WhatsApp number + explicit consent checkbox (per D1).
