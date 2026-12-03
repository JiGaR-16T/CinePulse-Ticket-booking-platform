# CinePulse — Prompt #4 Inspection & Spec Conflict Audit

## 1. Workspace State (Before Prompt #4 Changes)

- **Workspace Root:** `C:\Users\ankus\CinePulse`
- **Host OS & Shell:** `Windows_NT` (Windows PowerShell 5.1)
- **Docker Availability:** `docker` is **NOT INSTALLED** on this host (`where.exe docker` returned not found).
- **`V1__baseline.sql`:** Ends at line 424 with `-- ==== PROMPT #4 APPENDS FUNCTIONS, TRIGGERS AND FUNCTION ACLS BELOW ====`. Contains 30 tables (with C1 `chk_coupons_used_le_limit`), 25 explicit indexes + exclusion constraint, `vw_city_show_schedule`, and 5-tier grants (`19/4/2/4/1`).
- **Existing Tests (`backend/src/test/java/`):**
  - `com.cinepulse`: `ArchitectureTest.java`, `ContextLoadsTest.java`, `DependencyCompatibilityTest.java`
  - `com.cinepulse.db`: `AbstractPostgresIT.java`, `SchemaMigrationIT.java`, `ConstraintCatalogIT.java`, `GrantMatrixIT.java`, `ViewIT.java`, `ReferenceDataIT.java`, `InitScriptIT.java` (no `FixtureBuilder` yet).

## 2. Spec Function & Trigger Inventory (`research/bms_dbms.txt` Section 8.6)

Confirmed **9 functions** (`CREATE OR REPLACE FUNCTION`) and **6 triggers** (`CREATE TRIGGER`):

### Functions (9)
1. `fn_sync_movie_rating()` — Trigger function (`INVOKER`, `SET search_path = pg_catalog, public`) [line 1363]
2. `fn_protect_successful_payment()` — Trigger function (`INVOKER`, `SET search_path = pg_catalog, public`) [line 1407]
3. `fn_enforce_full_refund_invariant()` — Trigger function (`INVOKER`, `SET search_path = pg_catalog, public`) [line 1473]
4. `fn_protect_ticket_lifecycle()` — Trigger function (`INVOKER`, `SET search_path = pg_catalog, public`) [line 1543]
5. `fn_protect_booking_financials()` — Trigger function (`INVOKER`, `SET search_path = pg_catalog, public`) [line 1592]
6. `fn_protect_users_immutable_and_version()` — Trigger function (`INVOKER`, `SET search_path = pg_catalog, public`) [line 1621]
7. `fn_release_expired_holds(p_batch_size INT DEFAULT 100)` — Callable (`INVOKER`, `SET search_path = pg_catalog, public`) [line 1650]
8. `fn_register_customer(p_name VARCHAR, p_email VARCHAR, p_password_hash VARCHAR, p_phone VARCHAR DEFAULT NULL)` — Callable (`SECURITY DEFINER`, `SET search_path = pg_catalog, public`) [line 1732]
9. `fn_admin_change_user_role(p_actor_admin_id BIGINT, p_target_user_id BIGINT, p_new_role_name VARCHAR, p_reason VARCHAR DEFAULT NULL)` — Callable (`SECURITY DEFINER`, `SET search_path = pg_catalog, public`) [line 1805]

### Triggers (6)
1. `trg_reviews_sync` on `reviews` (`AFTER INSERT OR UPDATE OR DELETE`) -> `fn_sync_movie_rating()` [line 1397]
2. `trg_payments_protect_success` on `payments` (`BEFORE INSERT OR UPDATE OR DELETE`) -> `fn_protect_successful_payment()` [line 1464]
3. `trg_refunds_enforce_full` on `refunds` (`BEFORE INSERT OR UPDATE OR DELETE`) -> `fn_enforce_full_refund_invariant()` [line 1538]
4. `trg_tickets_protect_lifecycle` on `tickets` (`BEFORE INSERT OR UPDATE OR DELETE`) -> `fn_protect_ticket_lifecycle()` [line 1587]
5. `trg_bookings_protect_financials` on `bookings` (`BEFORE UPDATE OR DELETE`) -> `fn_protect_booking_financials()` [line 1616]
6. `trg_users_protect_version` on `users` (`BEFORE UPDATE OR DELETE`) -> `fn_protect_users_immutable_and_version()` [line 1642]

### Open Finding C13 (`fn_reconcile_next_whatsapp_webhook`)
- Referenced in prose at `research/bms_dbms.txt` line 591 (Section 6.9); zero `CREATE FUNCTION` DDL exists anywhere in the spec. Will not be invented; will be recorded in `docs/progress/decisions.md` as open item C13.

## 3. Conflicts / Contradictions Requiring User Decision Before Editing `V1__baseline.sql`

### Conflict 1 — Test #71 (`₹0.00` Refund Row vs. `refunds.amount > 0` & Spec Test #71)
- **Prompt #4 Step 4** states: *"#71 (zero-amount path: a 100%-discount CONFIRMED booking with a 0.00 SUCCESS payment and ACTIVE ticket is cancelled through the DB-level sequence ticket VOIDED, **refund INITIATED then PROCESSED with refunds.amount = payments.amount = 0.00**, seats AVAILABLE, booking CANCELLED, all trigger rules satisfied)"*.
- **Spec DDL + Prompt #3 `V1__baseline.sql` (`refunds` line 283):** `amount NUMERIC(10,2) NOT NULL CHECK (amount > 0)` — PostgreSQL rejects `0.00`.
- **Spec Section 8.6 `fn_enforce_full_refund_invariant()` (line 1528):** `IF v_pay_amount <= 0.00 THEN RAISE EXCEPTION 'Refund denied: zero-amount payment % cannot produce a positive refund row', NEW.payment_id; END IF;`
- **Spec Section 13.1 Test #71 (line 2540) & Section 6.5 (line 567):** Explicitly specifies that cancelling a `0.00` confirmed booking transitions booking to `CANCELLED`, ticket to `VOIDED`, seats to `AVAILABLE`, with **zero positive `refunds` row created (`NOT_APPLICABLE_ZERO_AMOUNT`)**.
- **Proposed Smallest Safe Fix:** Follow the spec (`V1` `CHECK (amount > 0)` + `fn_enforce_full_refund_invariant` rejecting `<= 0.00`): Test `#71` verifies that cancelling a 100%-discount `₹0.00` booking voids the ticket, releases seats, cancels the booking, creates **zero** `refunds` rows, and rejects any attempt to insert a `0.00` refund; and add a companion positive-amount refund test verifying `INITIATED -> PROCESSED` with `refunds.amount = payments.amount > 0`.

### Conflict 2 — Duplicate `LANGUAGE plpgsql` Clause in 5 Spec Trigger Functions
- **Spec Section 8.6** lines `1363/1395`, `1407/1462`, `1473/1536`, `1543/1585`, and `1592/1614` specify `LANGUAGE plpgsql` **twice** (once in the header `RETURNS TRIGGER LANGUAGE plpgsql SET search_path = pg_catalog, public AS $$` and again at the end `$$ LANGUAGE plpgsql;`). PostgreSQL 16 rejects duplicate `LANGUAGE` clauses when executing `CREATE FUNCTION`.
- **Proposed Smallest Safe Fix:** Keep `LANGUAGE plpgsql` once in the function header (`RETURNS TRIGGER LANGUAGE plpgsql SET search_path = pg_catalog, public AS $$`) and omit the duplicate trailing `LANGUAGE plpgsql` on those 5 functions, preserving every name, signature, body, and security attribute identically.
