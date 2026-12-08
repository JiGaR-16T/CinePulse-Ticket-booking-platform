# CinePulse Owner Setup Guide (External Integrations & Phone Access)

This guide covers every `UNKNOWN` item from **Prompt #27 Phase 0** with exact, beginner-friendly steps.  
**Important:** Never commit real keys, tokens, JSON credentials, or personal phone numbers to git. Store them only in `infra/secrets/`.

---

## (a) Create a Free TMDB Account & API Key

1. Go to [https://www.themoviedb.org/signup](https://www.themoviedb.org/signup) and create a free account (verify your email).
2. Log in and open **Settings → API** ([https://www.themoviedb.org/settings/api](https://www.themoviedb.org/settings/api)).
3. Click **Create** (choose **Developer**), accept the non-commercial API terms, and enter:
   - Application Name: `CinePulse College Project`
   - Application URL: `http://localhost:5173`
   - Summary: `Academic movie ticket booking demonstration app.`
4. Copy **both**:
   - **API Read Access Token (v4 auth)** → `TMDB_READ_ACCESS_TOKEN` (recommended)
   - **API Key (v3 auth)** → `TMDB_API_KEY`
5. Paste them into `infra/secrets/integrations.env` (see Section (g)).

---

## (b) Meta Developer Account, WhatsApp Test Number, Recipients & Utility Template

1. Go to [https://developers.facebook.com](https://developers.facebook.com) and sign in with a Facebook/Meta account.
2. Click **My Apps → Create App → Other → Business** (name it `CinePulse Demo`).
3. In the App Dashboard, find **WhatsApp → Set up** and select or create a test Meta Business Portfolio.
4. Open **WhatsApp → API Setup**:
   - Copy **Temporary Access Token** (or create a System User permanent token under Business Settings → System Users for longer demos) → `WHATSAPP_ACCESS_TOKEN`.
   - Copy **Phone number ID** (under the Meta test phone number) → `WHATSAPP_PHONE_NUMBER_ID`.
   - Note the Graph API version shown in the sample `curl` URL (e.g. `v22.0`) → `WHATSAPP_GRAPH_API_VERSION`.
5. **Add up to 5 Recipient WhatsApp Numbers (Sandbox Allow-List):**
   - Under **To**, click **Manage phone number list → Add phone number**.
   - Enter your E.164 WhatsApp number (e.g. `+919876543210`) and verify the 6-digit WhatsApp OTP sent to your phone.
   - *(Tip for 24-hour free-form text window)*: Send `"Hi CinePulse"` from your phone to the Meta test number shown on the page.
   - Put your E.164 number(s) in `infra/secrets/integrations.env` as `DEMO_WHATSAPP_NUMBER` / `DEMO_WHATSAPP_NUMBERS`.
6. **Copy App Secret & Verify Token:**
   - Open **App Settings → Basic → App Secret (Show)** → `WHATSAPP_APP_SECRET`.
   - Invent any random string (e.g. `cinepulse_verify_2026_secret`) → `WHATSAPP_VERIFY_TOKEN`.
7. **Create & Submit the Utility Template:**
   - Open **WhatsApp Manager → Message Templates → Create Template**.
   - Category: **Utility**, Language: **English**.
   - Template Name: `cinepulse_booking_confirmation` *(Note: `application.yml` defaults `WHATSAPP_TEMPLATE_NAME` to `cinepulse_booking_confirmed_v1`; set `WHATSAPP_TEMPLATE_NAME` in `integrations.env` to match whichever name you submit.)*
   - Body text (copy verbatim with variables `{{1}}`..`{{8}}` from spec Section 9.5.3):
     ```text
     🎉 Your CinePulse movie booking is confirmed!

     Hello {{1}},

     Your movie tickets have been successfully booked.

     🎬 Movie: {{2}}
     🏢 Theatre: {{3}}
     📅 Date: {{4}}
     🕒 Showtime: {{5}}
     💺 Seats: {{6}}
     🎟️ Booking ID: {{7}}
     💰 Amount: ₹{{8}}

     Payment: Demo Payment – No real money charged.

     Your digital ticket is ready. Open the CinePulse application and visit My Bookings to view your ticket.

     Enjoy your movie! 🍿
     ```
   - Provide sample values for `{{1}}`..`{{8}}` (e.g., `Ankush`, `Dune`, `CinePulse IMAX`, `2026-12-10`, `07:30 PM`, `A1, A2`, `CP-1042`, `650.00`) and click **Submit**.

---

## (c) Firebase Project, `google-services.json` & Backend Service Account Key

1. Open [https://console.firebase.google.com](https://console.firebase.google.com) and click **Create a project** (name: `cinepulse-demo`).
2. Add an **Android app**:
   - Android package name: `com.cinepulse.app` (must match Capacitor `appId`).
   - Download `google-services.json` and save it to:
     `frontend/android/app/google-services.json` *(must remain git-ignored)*.
3. Create a **Backend Service Account Key**:
   - In Firebase Console, click the gear icon → **Project settings → Service accounts**.
   - Click **Generate new private key** and save the JSON file to:
     `infra/secrets/firebase-service-account.json` *(must remain git-ignored)*.
4. Set `FIREBASE_CREDENTIALS_FILE=infra/secrets/firebase-service-account.json` in `infra/secrets/integrations.env`.

---

## (d) Android Studio, SDK Platform 36, Build-Tools & `ANDROID_HOME`

> **Host check result:** `C:\Users\ankus\AppData\Local\Android\Sdk` already exists on this machine with `platforms\android-36` and `build-tools\36.0.0`, **however** `$env:ANDROID_HOME` is currently set to the WinGet `platform-tools` folder (`C:\Users\ankus\AppData\Local\Microsoft\WinGet\Packages\Google.PlatformTools_...`).

1. If Android Studio is not installed, download it from [https://developer.android.com/studio](https://developer.android.com/studio) and ensure **Android SDK Platform 36** and **Android SDK Build-Tools 36.0.0** are checked in **SDK Manager**.
2. Fix `ANDROID_HOME` in Windows System/User Environment Variables:
   - Set `ANDROID_HOME` = `C:\Users\ankus\AppData\Local\Android\Sdk`
   - Ensure `%ANDROID_HOME%\platform-tools` is in `PATH`.
3. Open a new terminal and verify:
   ```powershell
   $env:ANDROID_HOME
   adb version
   ```

---

## (e) Enable Developer Options & USB Debugging on Your Phone

1. On your Android phone, open **Settings → About phone**.
2. Tap **Build number** 7 times until `"You are now a developer!"` appears.
3. Go to **Settings → System → Developer options** and turn ON **USB debugging**.
4. Connect the phone via USB cable (choose **File Transfer / MTP** mode if prompted) and tap **Allow** on the `"Allow USB debugging?"` RSA prompt.
5. Verify on your laptop:
   ```powershell
   adb devices
   ```
   Your phone must show `device` (not `unauthorized` or `offline`).

---

## (f) Phone Access Method: `LAN_SAME_WIFI` vs `HTTPS_TUNNEL`

Choose one method and record it in your go-ahead note (`PHONE_ACCESS_METHOD=LAN_SAME_WIFI` or `HTTPS_TUNNEL`):

### Option 1: `LAN_SAME_WIFI` (Simplest for live demo when phone & laptop share Wi-Fi)
1. Find your laptop's Wi-Fi IPv4 address:
   ```powershell
   ipconfig
   ```
   (Look for `IPv4 Address` under Wireless LAN adapter, e.g. `192.168.1.42`).
2. Allow inbound TCP ports `8080` (backend) and `5173` (web) on Private networks in Windows Firewall (run PowerShell as Administrator):
   ```powershell
   New-NetFirewallRule -DisplayName "CinePulse Dev Backend 8080" -Direction Inbound -Protocol TCP -LocalPort 8080 -Action Allow -Profile Private
   New-NetFirewallRule -DisplayName "CinePulse Dev Frontend 5173" -Direction Inbound -Protocol TCP -LocalPort 5173 -Action Allow -Profile Private
   ```
   *(Note: WhatsApp webhook callbacks from Meta still require a public HTTPS URL like Option 2.)*

### Option 2: `HTTPS_TUNNEL` (Required if testing Meta Webhooks or off-Wi-Fi phone)
1. Install Cloudflare Tunnel (`cloudflared`):
   ```powershell
   winget install --id Cloudflare.cloudflared
   ```
2. Start a quick tunnel to the backend:
   ```powershell
   cloudflared tunnel --url http://localhost:8080
   ```
3. Copy the generated `https://*.trycloudflare.com` URL:
   - Use `<tunnel-url>/api/v1/webhooks/whatsapp` as the Callback URL in Meta Developer Console (**WhatsApp → Configuration → Webhook**) with `WHATSAPP_VERIFY_TOKEN`.
   - Use `<tunnel-url>` as the APK API base URL in Phase 5.

---

## (g) Exact Format of `infra/secrets/integrations.env` (Placeholders Only)

Create `C:\Users\ankus\CinePulse\infra\secrets\integrations.env` (git-ignored) with these keys:

```dotenv
# TMDB Real Movie Catalogue & Posters (https://www.themoviedb.org/settings/api)
TMDB_READ_ACCESS_TOKEN=REPLACE_WITH_TMDB_V4_READ_ACCESS_TOKEN
TMDB_API_KEY=REPLACE_WITH_TMDB_V3_API_KEY

# Meta WhatsApp Cloud API (TEST mode only; LIVE remains disabled)
WHATSAPP_MODE=TEST
WHATSAPP_TEST_ENABLED=true
WHATSAPP_LIVE_ENABLED=false
WHATSAPP_GRAPH_API_VERSION=v22.0
WHATSAPP_PHONE_NUMBER_ID=REPLACE_WITH_META_TEST_PHONE_NUMBER_ID
WHATSAPP_ACCESS_TOKEN=REPLACE_WITH_META_ACCESS_TOKEN
WHATSAPP_APP_SECRET=REPLACE_WITH_META_APP_SECRET
WHATSAPP_VERIFY_TOKEN=REPLACE_WITH_ANY_RANDOM_VERIFY_TOKEN
WHATSAPP_USE_TEMPLATE=true
WHATSAPP_TEMPLATE_NAME=cinepulse_booking_confirmation

# Owner WhatsApp Sandbox Recipient(s) (E.164, up to 5 verified in Meta Console)
DEMO_WHATSAPP_NUMBER=+910000000000
DEMO_WHATSAPP_NUMBERS=+910000000000

# Firebase Cloud Messaging (Backend Service Account JSON path)
FIREBASE_CREDENTIALS_FILE=infra/secrets/firebase-service-account.json
```
