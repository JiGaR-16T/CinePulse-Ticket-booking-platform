# CinePulse — Prompt #4 Research Test Coverage (`#1–#117`)

> **Important Honesty Notice:** Docker Engine / Docker Compose v2 is **not installed** on this host. Therefore, all Testcontainers integration tests (`*IT`) listed below as **Implemented (Compiled)** have **NOT EXECUTED** against a live PostgreSQL 16 container yet. Only Prompt #1/`foundation-smoke` tests and compilation (`mvn clean verify`) executed.

## 1. Covered in Prompt #3 & #4 Test Suites (Implemented & Compiled — Runtime NOT EXECUTED without Docker)

| Research Test ID(s) | Test Class & Method | Scope Covered |
|---|---|---|
| **#1, #2, #3** (Sec 13 Payment triggers) | `TriggersAndLifecycleIT.test1_2_3_paymentStateMachineAndImmutability` | Direct `SUCCESS` insert blocked; `PENDING -> FAILED` immutable; terminal `UPDATE`/`DELETE` blocked |
| **#4, #5, #6** (Sec 13 Refund triggers) | `TriggersAndLifecycleIT.test4_5_6_refundStateMachineAndImmutability` | Direct `PROCESSED` insert blocked; `INITIATED -> FAILED -> PROCESSED`; `PROCESSED` immutable |
| **#7, #8, #9, #10, #11, #32** (Sec 13 Ticket triggers) | `TriggersAndLifecycleIT.test7_8_9_10_11_32_ticketLifecycleAndImmutability` | Premature `ACTIVE` insert blocked; `ACTIVE -> USED`; reversal blocked; identity column updates & `DELETE` blocked |
| **#12, #13** (Append-only snapshots/history) | `GrantMatrixIT.test12_13_groupDAppendOnlyRejectsUpdateAndDelete` | `booking_seats`, `booking_status_history`, `audit_logs`, `notification_delivery_attempts` reject `UPDATE` & `DELETE` (`42501`) |
| **#14, #25, #31, #34** (Bookings/Users delete & fee formula) | `TriggersAndLifecycleIT.test14_25_31_34_bookingFeeFormulaAndFinancialProtection` | Physical `DELETE` on `users`/`bookings` blocked; `chk_bk_total_math` fee cap (`150.00`); 10-step legal settlement retains `hold_expires_at` |
| **#1–#3 (Extensions/Grants)**, **#43–#44, #55** | `InitScriptIT` (`test1_2_3...`, `test43_44_55...`) & `GrantMatrixIT` | Extensions in `public`, `scram-sha-256`, `PUBLIC` lockdown, 3 non-privileged roles, 5-tier counts `19/4/2/4/1` |
| **#36, #37, #38** | `GrantMatrixIT.test36_37_38_cinepulseAppCannotMutateRolesOrUsersIdentityColumnsOrDeleteUsers` | `roles` mutations, `users.role_id`/`email` updates, and `DELETE users` denied (`42501`) |
| **#45, #46, #53, #54, #67** | `FunctionInventoryAndAclIT.test83_46...`, `RoleManagerFunctionIT.test45_53_54_67...` | `cinepulse_app` denied `fn_admin_change_user_role`; `cinepulse_role_manager` executes it cleanly, logs `audit_logs`, has zero table privileges |
| **#57, #58, #59, #60, #61, #64, #65** | `RegistrationFunctionIT` | Direct `users` `INSERT` & `users_id_seq` denied; caller role/id rejected; canonical `USER` role; duplicate email `23505`; `PUBLIC` zero `EXECUTE` |
| **#69** | `ViewIT.test69_vwCityShowScheduleUsesSecurityInvokerAndIsQueryableByAppOnly` | `vw_city_show_schedule` (`security_invoker=true`) queryable by `cinepulse_app`, denied for `cinepulse_role_manager` |
| **#70** | `ConstraintCatalogIT.test70...` & `TriggersAndLifecycleIT.test70...` | `bookings.coupon_id` `ON DELETE RESTRICT` structural FK + behavioural `DELETE FROM coupons` rejection |
| **#71 & #71-SUPP** | `TriggersAndLifecycleIT.test71...` & `test71Supp...` | Zero-amount cancellation (`VOIDED`, `AVAILABLE`, `CANCELLED`, 0 `refunds` rows, rejects `0.00` refund) + supplemental positive-amount `INITIATED -> PROCESSED` full refund |
| **#83, #84, #85, #86** | `FunctionInventoryAndAclIT` | Zero `PUBLIC` `EXECUTE` on all 9 functions; `ALTER DEFAULT PRIVILEGES`; trigger functions uncallable directly yet fire on DML; unprivileged probe login denied |
| **#99, #100, #101, #102, #103** | `HoldExpiryAndConcurrencyIT` | 5-col `ResultSetMetaData`; zero-seat expired `HOLD`; payment vs sweeper; cancel vs 2 concurrent `SKIP LOCKED` sweepers; parallel expired-seat reclaim + 10-thread hold race |
| **#104, #105, #106** | `RoleManagerFunctionIT` | Concurrent actor demotion race; reciprocal deadlock-free admin demotion; concurrent same-target `authz_version` monotonicity |
| **#108** | `RegistrationFunctionIT.test108_enforcesExactBcryptCost12Policy` | Accepts `$2a$12$`/`$2b$12$`/`$2y$12$`; rejects cost-10, cost-13, malformed, plaintext, `NULL`, `""` |
| **Review Sync Trigger** | `TriggersAndLifecycleIT.reviewSyncTriggerUpdatesRatingsAcrossInsertUpdateAndDelete` | `trg_reviews_sync` across `INSERT`, `UPDATE` (incl. `movie_id` change), and `DELETE` |
| **C1 Global Coupon Check** | `ConstraintCatalogIT.couponUsedCountExceedingUsageLimitIsRejected` | `chk_coupons_used_le_limit` rejects `used_count > usage_limit` |

## 2. Deferred to Later Prompts (with Reasons)

| Research Test ID(s) | Deferred Target Stage | Reason Deferred |
|---|---|---|
| **#4–#6, #26–#27, #30** (Frontend, Playwright, Capacitor 8 APK) | Frontend & Capacitor prompts | UI pages, auth context, and Capacitor Android APK are not implemented yet |
| **#15–#23, #72–#82** (WhatsApp Outbox, Fencing & Webhook Reconciliation) | Notification / Outbox prompt (Java) | Outbox worker, `RestClient` + WireMock, and Java `WhatsAppWebhookReconciler` (C13) are not implemented yet |
| **#24** (`tierPriceSummary[]` & showtime filters) | Showtime API & Frontend prompts | Showtime controller/service and frontend modal are not implemented yet |
| **#28–#29, #35, #66, #94–#98** (Dev seed `V100`, `DemoTicketBootstrapRunner`, `prod` isolation) | Seed & Bootstrap Runner prompt | `V100__dev_seed_data.sql` and `DemoTicketBootstrapRunner` are out of scope for Prompt #4 |
| **#33, #39–#42, #47–#52, #56, #62–#63, #68, #87–#93, #109** (Spring Services, Controllers, Security/JWT `authz_version`, MockMvc) | Auth, Booking, Payment, Admin REST prompts | Requires Java entities, services, `SecurityConfig`, `JwtAuthFilter`, `AdminRoleService`, `UserService` |
| **#107** (Compose `01-init-roles.sh` + mismatched secret fail-fast) | Infra Docker runtime / Spring DataSource startup | Docker unavailable (`verify-infra` check `g` covers TCP auth; Spring startup mismatch comes with backend DataSource config/tests) |
| **#110–#117** (Section 8.8 lifecycle triggers & narrowed grants) | **Prompt #5** | Prompt #4 explicitly excludes Section 8.8 triggers and `-- K1` narrowed grants (assigned to Prompt #5) |
