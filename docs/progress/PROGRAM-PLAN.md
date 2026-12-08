# CinePulse Product Upgrade Program — Master Plan (Prompt #27)

## Program Scope & Owner-Approved Deviations
1. **D1 (Compulsory WhatsApp & Real Test Sending):** WhatsApp number + explicit consent compulsory at registration and checkout (`POST /payments/simulate` returns `400 WHATSAPP_NUMBER_REQUIRED` if missing). Meta WhatsApp Cloud API runs in `TEST` mode (`LIVE` remains disabled) with automatic `MOCK` fallback when credentials are unset.
2. **D2 (Phone Push Notifications):** Firebase Cloud Messaging (FCM) push notifications to the Android APK via transactional outbox + worker. No SMS. Never blocks or rolls back bookings.
3. **D3 (TMDB Real Movie Data):** Movies, posters, backdrops, cast photos, trailers, genres, languages, and ratings imported from TMDB (`region=IN`) with CDN hot-linking and required TMDB attribution in footer & Help. Theatres, screens, shows, seats, and prices remain fictional/generated.
4. **D4 (Schema Additions):** New Flyway migration(s) only (never editing `V1`/`V2` or `V100`). Note: working tree currently has `V101__movie_enrichment_watchlist_preferences.sql` and `V102__dev_movie_metadata_source.sql` from the prior transformation; Phase 1 must reconcile version numbering with `V3__upgrade_program.sql` / `V101__dev_seed_expansion.sql`.
5. **D5 (Secrets Isolation):** All keys, tokens, Firebase files, and owner phone numbers reside exclusively in git-ignored `infra/secrets/` or env vars.

---

## Phases, Owner Inputs & Risks

| Phase | Goal | Required Owner Inputs | Key Risks & Mitigations |
| --- | --- | --- | --- |
| **Phase 0** | Preflight, Baseline Gates, UI Audit Screenshots, Setup Guide, Issue Report | None (reports `UNKNOWN`s) | Working tree already has uncommitted transformation edits + `V101`/`V102` migrations; document clearly before Phase 1. |
| **Phase 1** | TMDB Real Data Importer (60–100 `IN` movies), `ShowAutoScheduler`, `V3` + `V101` Dev Seed Expansion (12 cities, 80+ reviews), Poster/Backdrop UI | `TMDB_API_KEY` / `TMDB_READ_ACCESS_TOKEN` (fallback: WireMock + fixtures) | Flyway version collision (`V101` already in working tree); TMDB rate limits (mitigate with bounded retries/backoff & caching). |
| **Phase 2** | Reference Image Analysis, 5 Design Direction Idea Boards (1440x900 & 390x844), Wireframes & High-Fidelity Mockups (`GO PHASE 2B`) | Reference images in `docs/design/references/` + `DESIGN_DIRECTION_CHOICE` | 4 reference screenshots were uploaded in chat; owner should also place files in `docs/design/references/` or confirm using the 4 chat images. |
| **Phase 3** | Implement Approved Redesign across Customer & Admin Pages + Axe + `COMPARISON.md` | Approved `docs/design/APPROVAL.md` | E2E selector drift or contrast regressions; run full `axe` + Vitest + Playwright checks. |
| **Phase 4** | Compulsory WhatsApp Number, Meta Cloud API `TEST` Sending, FCM Push Tokens & Android Push | `META_WHATSAPP_TEST_CREDENTIALS`, `OWNER_WHATSAPP_NUMBERS_FOR_TESTING`, `FIREBASE_PROJECT` (fallback: WireMock/fake sender) | Meta 24h window / template approval (`cinepulse_booking_confirmation` vs `cinepulse_booking_confirmed_v1`); webhook requires HTTPS tunnel. |
| **Phase 5** | Phone-Ready Debug APK (`LAN_SAME_WIFI` or `HTTPS_TUNNEL`), `dev-up.ps1` Integration, Real Phone Verification & Final Audit | `ANDROID_SDK_INSTALLED` (`ANDROID_HOME` fix), `PHONE_ACCESS_METHOD`, USB-connected phone (`adb devices`) | `ANDROID_HOME` currently points to WinGet `platform-tools`; firewall/tunnel needed for phone-to-laptop API access. |
