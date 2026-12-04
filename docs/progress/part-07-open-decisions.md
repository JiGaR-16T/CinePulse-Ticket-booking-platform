# CinePulse Prompt #7 Addendum — Verbatim Spec Quotes for Open Decisions

This file records the exact verbatim passages from `research/bms_dbms.txt` (`v2.14`) alongside the current Prompt #7 implementation without altering runtime behaviour.

---

## 1. Password Rule

### Verbatim Spec Quotes (`research/bms_dbms.txt`)

1. **Section `4.4` (Customer Registration `/register`), line `179`:**
   > `8. **Data Displayed:** Input fields, strength hint (\`8+ chars, uppercase, number\`), server conflict errors.`

2. **Section `4.4` (Customer Registration `/register`), line `183`:**
   > `12. **Validation Rules:** Name \`2–120\` chars; valid unique email; phone \`10–15\` digits (optional); password \`>= 8\` chars; \`confirmPassword === password\`; Terms checked.`

3. **Section `4.5` (Forgot & Reset Password `/forgot-password`), line `198`:**
   > `12. **Validation Rules:** Valid email regex; token non-blank; new password \`>= 8\` chars and matches confirmation.`

4. **Section `4.22` (User Profile, WhatsApp Opt-In & Account Settings `/profile`), line `453`:**
   > `12. **Validation Rules:** Name \`2–120\` chars; \`whatsappNumber\` E.164 regex (\`+[1-9]\d{9,14}\`) when \`whatsappOptIn=true\`; new password \`>= 8\` chars; \`email\` read-only.`

5. **Section `12.2` (Password, Integration Secret Isolation & API Security Controls), line `2486`:**
   > `- **Passwords & Resets:** BCrypt (\`strength=12\`); password-reset tokens CSPRNG 256-bit, **hashed before storage**, single-use, \`15-minute\` expiry, invalidated upon use.`

6. **Section `7.1` (`AuthController` / `MobileAuthController` / `UserController`), lines `616`, `622`, `625`:**
   - Line `616`: `` `POST` | `/api/v1/users/register` ... `{ name, email, phone?, password }` ... `UserService hashes BCrypt-12 server-side -> invokes SECURITY DEFINER fn_register_customer(...)` ``
   - Line `622`: `` `POST` | `/api/v1/users/reset-password` ... `{ token, newPassword }` ... `updates BCrypt-12 password` ``
   - Line `625`: `` `PUT` | `/api/v1/users/me/password` ... `{ currentPassword, newPassword }` ... `updates BCrypt-12` ``

### Current Implementation
- `ValidPasswordValidator` ([ValidPasswordValidator.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/common/ValidPasswordValidator.java)) enforces **`8..72` UTF-8 bytes** (matching BCrypt's 72-byte limit), at least **one letter (`Character::isLetter`)**, and at least **one digit (`Character::isDigit`)** on registration, password reset, and password change, hashed via `BCryptPasswordEncoder(BCryptVersion.$2A, 12)`.

---

## 2. Password Reset Token Delivery & `devResetToken`

### Verbatim Spec Quotes (`research/bms_dbms.txt`)

1. **Section `4.5` (Forgot & Reset Password `/forgot-password`), lines `187–188`:**
   > `1. **Purpose:** Allow customers to recover access using a simulated time-limited reset token without external SMTP dependency.`
   > `2. **Layout:** Two-step card: Step 1 requests email; Step 2 accepts reset token (surfaced clearly in dev/simulation response banner for college/local demo) + New Password + Confirm Password.`

2. **Section `4.5`, line `194`:**
   > `8. **Data Displayed:** Email input, simulated token helper notice (non-production mode only), password fields.`

3. **Section `4.5`, line `197`:**
   > `11. **Error States:** \`400 Bad Request\` / \`410 Gone\` ("Invalid or expired reset token"), unknown email returns uniform safe acknowledgment (\`200 OK\`) or dev indicator.`

4. **Section `7.1`, line `621`:**
   > ``| `[Proposed]` | `POST` | `/api/v1/users/forgot-password` | Public | `{ email }` | `200 OK`: `{ message, devResetToken? }` (256-bit token stored SHA-256 hashed in Redis `15m` single-use); `429` rate limit | `AuthController` → `UserService` → `users, audit_logs` (+ Redis) |``

5. **Section `12.2`, line `2486`:**
   > `- **Passwords & Resets:** BCrypt (\`strength=12\`); password-reset tokens CSPRNG 256-bit, **hashed before storage**, single-use, \`15-minute\` expiry, invalidated upon use.`

### Current Implementation
- `AuthService.forgotPassword` ([AuthService.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/auth/AuthService.java)) generates a 256-bit CSPRNG token, stores `SHA-256(rawResetToken)` under Redis key `auth:pwreset:{sha256}` with TTL `password-reset-ttl-seconds` (`900s` default), always returns HTTP `200 OK` with an identical anti-enumeration `message`, and sets `devResetToken` **only** when the `dev` profile is active (`null` / omitted in non-`dev` profiles). No external SMTP/email integration exists yet.

---

## 3. WhatsApp Consent Source Value on Profile Edits

### Verbatim Spec Quote (`research/bms_dbms.txt`)

1. **Section `4.22` (User Profile, WhatsApp Opt-In & Account Settings `/profile`), line `446`:**
   > `5. **User Interactions:** New accounts default to \`whatsapp_opt_in = false\` and \`whatsapp_number = null\`. Enabling opt-in requires entering a valid E.164 WhatsApp number and checking explicit consent (\`whatsapp_opted_in_at = NOW()\`, \`whatsapp_consent_source = 'PROFILE_SETTINGS'\`); ...`

### Current Implementation
- `UserService.updateProfile` ([UserService.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/user/UserService.java)) sets `whatsapp_opted_in_at = COALESCE(whatsapp_opted_in_at, NOW())` and `whatsapp_consent_source = 'PROFILE_SETTINGS'` when `whatsappOptIn = true` with a valid E.164 `whatsappNumber`, and preserves prior consent audit columns when `whatsappOptIn = false`.
