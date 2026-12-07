# CinePulse Known Limitations & Scope Boundaries

1. **Payment Gateway (`PAYMENT_MODE=MOCK` only):**
   - Real payment gateway adapters (Razorpay / Stripe / UPI live capture & webhook signature verification against external PSPs) are intentionally out of scope.
   - Startup fail-fast guards enforce `PAYMENT_MODE=MOCK` in all profiles including `prod`.
2. **WhatsApp Notifications (`WHATSAPP_MODE=MOCK` or `TEST` only):**
   - `WHATSAPP_LIVE_ENABLED=true` is permanently blocked at startup.
   - `TEST` mode integrates with the Meta WhatsApp Cloud API sandbox, which is subject to Meta's **5-recipient sandbox allowlist** limit.
3. **Ticket QR Payload Sensitivity:**
   - Digital ticket QR payloads are HMAC-SHA256 signed server-side and verified at gate scan (`/api/v1/admin/tickets/validate`). Offline gate scanning without backend connectivity is not supported.
4. **Capacitor 8 Android Release Signing:**
   - Debug APK (`assembleDebug`) builds and static release checks (`npm run android:release:check`) are verified, while production keystore (`.jks`) credentials are intentionally omitted from the repository and must be supplied by the release pipeline for Play Store builds.
5. **Client Error Telemetry / APM:**
   - Structured JSON logging and Spring Boot Actuator (`/actuator/health`, Prometheus-ready metrics) are included; external APM/SaaS error-tracking SDKs (e.g., Sentry) are not bundled.
