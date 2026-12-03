# CinePulse — Prompt #3 Schema & Specification Notes

1. **Correction C1 (`coupons.chk_coupons_used_le_limit`):**
   - Spec Section 8.5 (`coupons` table DDL) omitted `CHECK (used_count <= usage_limit)`, whereas Section 8.8C treats it as baseline.
   - Added `CONSTRAINT chk_coupons_used_le_limit CHECK (used_count <= usage_limit)` in `V1__baseline.sql` while keeping `usage_limit > 0` and `used_count >= 0`.

2. **Sequences (`BIGSERIAL` vs Identity Columns):**
   - All 25 single-column primary key tables in spec Section 8.5 use `BIGSERIAL PRIMARY KEY` (which creates `<table_name>_id_seq`), and the 5 remaining tables (`movie_genres`, `movie_languages`, `movie_formats`, `screen_formats`, `booking_seats`) use composite primary keys with no sequences.
   - Granted `USAGE, SELECT` on the 23 sequences corresponding to tables where `cinepulse_app` performs direct `INSERT` (`cities_id_seq` through `notification_delivery_attempts_id_seq`).
   - Explicitly excluded and revoked `users_id_seq` and `roles_id_seq` from `PUBLIC`, `cinepulse_app`, and `cinepulse_role_manager`.

3. **Group C Column-Level Grants (`users` and `tickets`):**
   - Verified all column names in Prompt #3 Step 3 Group C match Section 8.5 DDL 1:1:
     - `users` (`SELECT` + `UPDATE` on `name, password, phone, whatsapp_number, whatsapp_opt_in, whatsapp_opted_in_at, whatsapp_consent_source, ticket_mode, fb_preference, is_active, authz_version, updated_at`; excludes `id, role_id, email, created_at`; no `INSERT`, no `DELETE`).
     - `tickets` (`SELECT, INSERT` + `UPDATE` on `status, scanned_at, scanned_by_user_id, voided_at`; excludes `id, booking_id, ticket_code, qr_nonce, key_version, qr_token_hash, delivery_mode, issued_at`; no `DELETE`).

4. **Prompt #5 Narrowing Marker (`-- K1`):**
   - Added `-- K1: UPDATE columns of show_seats and coupons are narrowed in Prompt #5` adjacent to the `show_seats` and `coupons` grants in `V1__baseline.sql`.

5. **Functions & Triggers Deferred to Prompt #4 / #5:**
   - Spec Section 8.6 defines `vw_city_show_schedule` (included in `V1__baseline.sql` with `WITH (security_invoker = true)`) followed by 6 trigger functions/triggers and 3 callable functions (`fn_release_expired_holds`, `fn_register_customer`, `fn_admin_change_user_role`) + function ACLs.
   - Those functions, triggers, and function ACLs are excluded from Prompt #3 and will be appended below `-- ==== PROMPT #4 APPENDS FUNCTIONS, TRIGGERS AND FUNCTION ACLS BELOW ====` in Prompt #4.

6. **Spec Path Note:**
   - Prompt #3 text references `docs/research/bms_dbms.txt`; per Revised Prompt #1, the read-only specification (`v2.14 Final — Research Handoff`) lives at `research/bms_dbms.txt`.
