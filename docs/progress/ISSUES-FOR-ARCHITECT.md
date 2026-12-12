# ISSUES FOR ARCHITECT & OWNER (Prompt #27 — Final Status after Phase 5)

## BLOCKERS NEEDING OWNER INPUT (External Credentials & Physical Device)
1. **`TMDB_API_KEY` / `TMDB_READ_ACCESS_TOKEN`:** `UNKNOWN` — Live TMDB catalogue import (`POST /api/v1/admin/catalog/import` against real `api.themoviedb.org`) was **NOT EXECUTED** (verified with WireMock in `TmdbWireMockTest`). Add to git-ignored `infra/secrets/integrations.env`.
2. **`META_WHATSAPP_TEST_CREDENTIALS` & `OWNER_WHATSAPP_NUMBERS_FOR_TESTING`:** `UNKNOWN` — Live Meta Cloud API message delivery was **NOT EXECUTED** (verified with `MockRestServiceServer` / `WhatsAppClientUnitTest` including error `131030`, plus `PaymentWhatsappTestModeOutboxIT`). Add credentials and up to 5 sandbox-verified E.164 numbers to `infra/secrets/integrations.env`.
3. **`FIREBASE_PROJECT` (`google-services.json` & `firebase-service-account.json`):** `UNKNOWN` — Live FCM push delivery to a physical phone was **NOT EXECUTED** (verified with `FirebasePushDispatcherUnitTest` and `PushNotificationsBridge`). Place `google-services.json` in `frontend/android/app/` (git-ignored) and set `FIREBASE_CREDENTIALS_FILE` in `infra/secrets/integrations.env`.
4. **Physical Android Device (`adb devices` = 0 attached):** Live APK installation (`adb install`) and on-device smoke testing were **NOT EXECUTED**.

---

## Resolved Across Phases 0–5
- **DESIGN_DIRECTION_CHOICE:** Approved **Direction 5 (Midnight Cinema Hybrid)** with 3 consolidated themes (`midnight-cinema`, `pure-light`, `royal-gold`) in `docs/design/APPROVAL.md` and `frontend/src/styles/themes.ts`.
- **ISSUE-001 (Resolved):** `V3__upgrade_program.sql` (`common`) + `V101__dev_seed_expansion.sql` (`dev`) + JPA entities + spec-lock ITs updated and verified.
- **ISSUE-002 (Resolved):** `frontend/src/types/{auth,catalog,notification}.ts` synced (`npm run gen:types-check` reports 0 drift).
- **ISSUE-003 (Resolved for Build):** Overrode `$env:ANDROID_HOME = 'C:\Users\ankus\AppData\Local\Android\Sdk'` (where `platforms\android-36` & `build-tools\36.0.0` are installed); `npm run android:debug` built `frontend/android/app/build/outputs/apk/debug/app-debug.apk` (8,751,795 bytes) and `npm run android:release:check` passed.
- **ISSUE-004 (Workaround Ready):** `scripts/dev-up.ps1` now automatically loads `infra/secrets/integrations.env` when created by the owner per `docs/progress/OWNER-SETUP-GUIDE.md` while keeping `WHATSAPP_LIVE_ENABLED=false`.

---

## Prompt #28 Status
- **NOT EXECUTED — On-device Android APK walkthrough (`adb devices` = 0 attached):** Debug APK rebuilt cleanly (`frontend/android/app/build/outputs/apk/debug/app-debug.apk`, 19,946,097 bytes) and `npm run android:release:check` passed, but no physical Android device or emulator was attached via ADB, so installing and manually verifying trailer links, 15-day DateStrip, and Seat POV layout inside the Android WebView shell was NOT EXECUTED.
- **Transient Scheduler Race Observed During Full `clean verify`:** Full `mvnw.cmd -B clean verify` ran 209 integration tests with 208 passing and 1 failure (`BookingHoldAndSchedulerIT.schedulerBatchSweeps150ExpiredHoldsAndNullSeatOrphans`: swept 54 instead of `>= 150` because the background `@Scheduled` hold-expiry job ran mid-setup). Re-running `BookingHoldAndSchedulerIT` passed `9/9` with 0 failures.
