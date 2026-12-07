# Known Issues & Open Decisions Intake (Prompt #23 Step 0)

Collected from `docs/progress/decisions.md` and `docs/progress/part-*.md` prior to executing Prompt #23 suites.

---

## 1. Security & Trust-Boundary Caveats

1. **Capacitor Origin vs. APK Integrity (`decisions.md` Prompt #22 #5):**
   - `/api/v1/mobile/auth/**` enforces `Origin: https://localhost` via `OriginGuardFilter` + `CorsConfig` to block browser web origins, but HTTP `Origin` headers cannot cryptographically attest a genuine unmodified APK binary (Play Integrity attestation is out of scope).
2. **`ROLE_MANAGER_DB_PASSWORD` & `p_actor_admin_id` Trust Boundary (`research/bms_dbms.txt` Sec 12.2, `decisions.md`):**
   - `ROLE_MANAGER_DB_PASSWORD` is a privileged server-side secret; `fn_admin_change_user_role` validates `p_actor_admin_id` via deterministic ascending `id` row locks rather than cryptographic proof of individual caller identity.
3. **Host TLS Termination:**
   - Local Spring Boot runs HTTP (`:8080`); TLS termination is a deployment-tier concern (reverse proxy / ingress) outside local dev.
4. **Capacitor Release Signing Keystore:**
   - `gradlew.bat assembleRelease` builds `app-release-unsigned.apk` (`3,504,359` bytes); no release signing keystore is committed or configured.

---

## 2. Spec Ambiguities & Business-Rule Reconciliations

1. **Password Complexity (`part-07-open-decisions.md` #1):**
   - Spec Section `4.4` shows hint `8+ chars, uppercase, number`, while validation rules say `>= 8` chars. Current implementation enforces `8..72` UTF-8 bytes + `>= 1` letter + `>= 1` digit (`ValidPasswordValidator`), without requiring uppercase specifically.
2. **Password Reset Delivery (`part-07-open-decisions.md` #2, `decisions.md`):**
   - No SMTP integration; `POST /api/v1/users/forgot-password` returns `devResetToken` in JSON only under `SPRING_PROFILES_ACTIVE=dev`.
3. **Coupon Usage on `CONFIRMED -> CANCELLED` (`decisions.md`):**
   - Coupon usage is **retained (no restoration)** on `CONFIRMED -> CANCELLED` (`coupon_usage` remains append-only; `coupons.used_count` never decrements).
4. **First-Visit City Requirement vs. Spec Auto-Default (`decisions.md`):**
   - Prompt #18 requires showing the City Picker modal on first visit (`cityId === null`) rather than silently auto-selecting Mumbai; `CityPickerModal` cannot be dismissed until a city is selected.
5. **Cancellation Cutoff Configurability (`research/bms_dbms.txt` Sec 4.21, 14):**
   - 2-hour pre-showtime cutoff (`business.cancelCutoffHours`), `10%` / `₹150.00` fee cap, `10`-seat limit, and `10m` hold TTL are configurable business rules.
6. **WhatsApp `LIVE` Mode Permanently Disabled (`research/bms_dbms.txt` Sec 14):**
   - `WHATSAPP_LIVE_ENABLED=false`; `MOCK` is default and `TEST` uses Meta sandbox / WireMock in tests.

---

## 3. Environment & Tooling Notes

1. **Shell `ANDROID_HOME` & `JAVA_HOME`:**
   - Host inherited `ANDROID_HOME` points to WinGet `PlatformTools` and `JAVA_HOME` is empty unless explicitly set to `C:\Users\ankus\AppData\Local\Android\Sdk` and `C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot`.
2. **E2E Browser Prerequisite:**
   - `@playwright/test` and Chromium browser binary must be verified/installed in `frontend/` before running Playwright E2E.
