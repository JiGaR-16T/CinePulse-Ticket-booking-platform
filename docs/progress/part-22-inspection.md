# Prompt #22 Workspace Inspection — Capacitor 8 Android App

Date: 2026-12-07
Host OS: `Windows_NT` (Windows PowerShell 5.1)

## 1. Environment & Toolchain Status (Precheck)

- **JDK 21:** `C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot` (installed, verified).
- **Node.js / npm:** `v26.7.0` / `npm 11.19.0`.
- **Android SDK:** `ANDROID_HOME` currently points to WinGet `Google.PlatformTools` (`adb.exe` only); **full Android SDK (`platforms;android-36`, `build-tools`, Android Studio, Gradle build SDK) is absent (`AppData\Local\Android\Sdk` does not exist)**. All Capacitor config, Android manifests/resources, JS/TS platform layer, build scripts, static verification script, and mocked unit tests will be completed and run; Gradle APK assembly will be attempted or reported honestly as `NOT EXECUTED` if SDK platforms are absent.

## 2. Current Frontend Config & Environment Variables

- [frontend/package.json](file:///c:/Users/ankus/CinePulse/frontend/package.json): React `19.3.1`, Vite `8.4.1`, TypeScript `~6.0.3`, Tailwind CSS `^4.3.5`, `react-router-dom` `^7.18.7`, `axios` `^1.22.0`, `qrcode.react` `^4.2.0`, `jsqr` `^1.4.0`. No `@capacitor/*` packages installed prior to Prompt #22.
- [frontend/index.html](file:///c:/Users/ankus/CinePulse/frontend/index.html): Already declares `<meta name="viewport" content="width=device-width, initial-scale=1.0, viewport-fit=cover" />`.
- [frontend/vite.config.ts](file:///c:/Users/ankus/CinePulse/frontend/vite.config.ts): Proxies `/api` to `http://localhost:8080` (`changeOrigin: false`); no release-HTTPS enforcement plugin/check yet.
- [frontend/.env.example](file:///c:/Users/ankus/CinePulse/frontend/.env.example): `VITE_API_BASE_URL=/api/v1` (`client.ts` falls back to `'/api/v1'`). Note that release Capacitor builds require an explicit `https://` `VITE_API_BASE_URL` baked at build time (`CAP_ENV !== 'debug'`).
- [frontend/src/styles/index.css](file:///c:/Users/ankus/CinePulse/frontend/src/styles/index.css) & [CustomerLayout.tsx](file:///c:/Users/ankus/CinePulse/frontend/src/layouts/CustomerLayout.tsx): `.safe-top` and `.safe-bottom` (`env(safe-area-inset-top/bottom, 0px)`) already used on headers/drawers/mobile pill bottom bar.

## 3. Existing Auth, Back Handler & Scanner Abstractions

- **`AuthStorage` ([frontend/src/lib/storage.ts](file:///c:/Users/ankus/CinePulse/frontend/src/lib/storage.ts)):**
  - `getAccessToken(): string | null`
  - `getCsrfToken(): string | null`
  - `setSession(accessToken: string, csrfToken?: string | null): void`
  - `clear(): void`
  - `WebAuthStorage` stores `accessToken` + `csrfToken` strictly in JS memory (`localStorage` is restricted to `cinepulse_selected_city`).
- **`AuthProvider` & `apiClient` ([AuthProvider.tsx](file:///c:/Users/ankus/CinePulse/frontend/src/app/AuthProvider.tsx), [client.ts](file:///c:/Users/ankus/CinePulse/frontend/src/api/client.ts)):**
  - Currently wired directly to web cookie/CSRF auth (`/users/login`, `/users/refresh`, `/users/logout`) with single-flight `refreshInFlight` queueing on `401`.
  - Backend [MobileAuthController.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/auth/MobileAuthController.java) exposes `POST /api/v1/mobile/auth/login`, `POST /api/v1/mobile/auth/refresh`, and `POST /api/v1/mobile/auth/logout` accepting JSON `{ refreshToken }` (`MobileRefreshRequest`) and returning `{ accessToken, refreshToken, tokenType, expiresInSec, user }` (`MobileAuthResponse`, already typed in [auth.ts](file:///c:/Users/ankus/CinePulse/frontend/src/types/auth.ts)), enforcing `https://localhost` origin & blocking browser origins (`http://localhost:5173`).
- **`useBackHandler` ([frontend/src/hooks/useBackHandler.ts](file:///c:/Users/ankus/CinePulse/frontend/src/hooks/useBackHandler.ts)):**
  - Already invoked inside `useDialogAccessibility` ([dialogUtils.ts](file:///c:/Users/ankus/CinePulse/frontend/src/components/ui/dialogUtils.ts)) for every `Modal` and `Drawer`. Currently a web no-op; ready for a LIFO handler stack wired to `@capacitor/app` `backButton` listener.
- **Scanner Component ([QrCameraScanner.tsx](file:///c:/Users/ankus/CinePulse/frontend/src/features/admin/QrCameraScanner.tsx)):**
  - Self-contained props: `{ onResult, onError?, enabled?, cooldownMs? }` using `navigator.mediaDevices.getUserMedia` + `BarcodeDetector` + `jsqr` fallback. Needs runtime camera permission helper invocation only inside Admin scanner flow (`requestCameraPermissionIfNative` before enabling camera), without altering `QrCameraScanner`'s core API.
