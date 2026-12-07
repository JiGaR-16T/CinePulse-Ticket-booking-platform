# CinePulse 117-Test Traceability Matrix (Section 13 #1-#117)

Machine-readable CSV: [test-traceability.csv](file:///c:/Users/ankus/CinePulse/docs/progress/test-traceability.csv)

## 1. Summary by Status (Total: 117)

| Status | Count |
|---|---|
| PASSED | 117 |

## 2. Summary by Domain

| Domain | Total | PASSED | FAILED | NOT EXECUTED | NOT IMPLEMENTED |
|---|---|---|---|---|---|
| Android / Capacitor | 2 | 2 | 0 | 0 | 0 |
| BCrypt Policy | 2 | 2 | 0 | 0 | 0 |
| Booking Financial | 1 |  | 0 | 0 | 0 |
| Booking Lifecycle | 2 | 2 | 0 | 0 | 0 |
| Concurrency / Lock Order | 3 | 3 | 0 | 0 | 0 |
| Controlled Registration | 13 | 13 | 0 | 0 | 0 |
| Coupon & Financial | 2 | 2 | 0 | 0 | 0 |
| Coupon Concurrency | 1 |  | 0 | 0 | 0 |
| Coupon Ledger | 1 |  | 0 | 0 | 0 |
| DB Function ACLs | 3 | 3 | 0 | 0 | 0 |
| DB Provisioning | 1 |  | 0 | 0 | 0 |
| DB Role Isolation | 14 | 14 | 0 | 0 | 0 |
| DB Trigger Lockdown | 1 |  | 0 | 0 | 0 |
| Dev Seed & Auth | 2 | 2 | 0 | 0 | 0 |
| Flyway Migration | 4 | 4 | 0 | 0 | 0 |
| Frontend & E2E | 1 |  | 0 | 0 | 0 |
| Frontend & Pricing | 2 | 2 | 0 | 0 | 0 |
| JWT Invalidation | 7 | 7 | 0 | 0 | 0 |
| Payment Order | 4 | 4 | 0 | 0 | 0 |
| Payments & Refunds | 6 | 6 | 0 | 0 | 0 |
| RBAC & Security | 7 | 7 | 0 | 0 | 0 |
| Role-Change Concurrency | 3 | 3 | 0 | 0 | 0 |
| Runtime Role Bypass | 1 |  | 0 | 0 | 0 |
| Seat Concurrency | 1 |  | 0 | 0 | 0 |
| Seat Lifecycle | 1 |  | 0 | 0 | 0 |
| Seed Profile Guard | 1 |  | 0 | 0 | 0 |
| SQL-to-Java Contract | 2 | 2 | 0 | 0 | 0 |
| Stack & Auth | 1 |  | 0 | 0 | 0 |
| Tickets & Lifecycle | 8 | 8 | 0 | 0 | 0 |
| WhatsApp & Outbox | 9 | 9 | 0 | 0 | 0 |
| WhatsApp Reconciliation | 11 | 11 | 0 | 0 | 0 |

## 3. Full Traceability (#1-#117)

| ID | Objective | Domain | Implementing Test | Layer | Status | Evidence | Notes |
|---|---|---|---|---|---|---|---|
| #1 | Reject direct payment INSERT as SUCCESS or invalid state | Payments & Refunds | `TriggersAndLifecycleIT` | DB/IT | **PASSED** | `mvnw clean verify` | PG trigger enforces PENDING + null paid_at + HOLD booking |
| #2 | Payment PENDING -> SUCCESS/FAILED/CANCELLED/TIMED_OUT transitions | Payments & Refunds | `PaymentSimulationOutcomeAndIdempotencyIT` | API/IT | **PASSED** | `mvnw clean verify` | All 4 simulated outcomes verified |
| #3 | Reject terminal payment UPDATE and DELETE | Payments & Refunds | `TriggersAndLifecycleIT` | DB/IT | **PASSED** | `mvnw clean verify` | Immutability trigger blocks updates/deletes |
| #4 | Reject direct refund INSERT as PROCESSED | Payments & Refunds | `TriggersAndLifecycleIT` | DB/IT | **PASSED** | `mvnw clean verify` | PG trigger enforces INITIATED + null completed_at |
| #5 | Refund INITIATED -> PROCESSED/FAILED & FAILED -> PROCESSED | Payments & Refunds | `RefundFailureRetryAndShowCancelIsolationIT` | API/IT | **PASSED** | `mvnw clean verify` | Retry flow verified |
| #6 | Reject PROCESSED refund UPDATE and DELETE | Payments & Refunds | `TriggersAndLifecycleIT` | DB/IT | **PASSED** | `mvnw clean verify` | Full-refund equality & immutability |
| #7 | Reject direct tickets INSERT as USED or VOIDED | Tickets & Lifecycle | `TriggersAndLifecycleIT` | DB/IT | **PASSED** | `mvnw clean verify` | trg_tickets_protect_lifecycle enforces ACTIVE |
| #8 | Ticket ACTIVE -> USED and ACTIVE -> VOIDED transitions | Tickets & Lifecycle | `TriggersAndLifecycleIT;RunnerIT` | DB/API/IT | **PASSED** | `mvnw clean verify` | Gate validate & booking cancel transitions |
| #9 | Reject terminal ticket reversal (USED/VOIDED) | Tickets & Lifecycle | `TriggersAndLifecycleIT;RunnerIT` | DB/API/IT | **PASSED** | `mvnw clean verify` | Second scan returns 409 |
| #10 | Reject ticket identity column updates | Tickets & Lifecycle | `TriggersAndLifecycleIT;GrantMatrixIT` | DB/IT | **PASSED** | `mvnw clean verify` | Column grants + trigger protection |
| #11 | Reject ticket DELETE | Tickets & Lifecycle | `GrantMatrixIT;TriggersAndLifecycleIT` | DB/IT | **PASSED** | `mvnw clean verify` | 5-tier grants deny DELETE on tickets |
| #12 | Reject booking_seats UPDATE and DELETE | Tickets & Lifecycle | `GrantMatrixIT` | DB/IT | **PASSED** | `mvnw clean verify` | SQLSTATE 42501 append-only |
| #13 | Reject booking_status_history UPDATE and DELETE | Tickets & Lifecycle | `GrantMatrixIT` | DB/IT | **PASSED** | `mvnw clean verify` | SQLSTATE 42501 append-only |
| #14 | Reject physical DELETE on users/bookings; audit_logs ON DELETE RESTRICT | Tickets & Lifecycle | `GrantMatrixIT;AuditServiceIT` | DB/IT | **PASSED** | `mvnw clean verify` | Preserves attribution |
| #15 | Persist early webhook in audit_logs pre-200 OK | WhatsApp & Outbox | `WhatsAppWebhookEndpointIT` | API/IT | **PASSED** | `mvnw clean verify` | uq_al_dedup_key persisted pre-200 |
| #16 | Reconcile unmatched webhook once wamid saved | WhatsApp & Outbox | `WhatsAppReconciliationMatrixAndConcurrencyIT` | API/IT | **PASSED** | `mvnw clean verify` | WHATSAPP_WEBHOOK_APPLIED |
| #17 | Duplicate & out-of-order webhooks obey monotonic timestamps | WhatsApp & Outbox | `WhatsAppReconciliationMatrixAndConcurrencyIT` | API/IT | **PASSED** | `mvnw clean verify` | READ never regresses |
| #18 | Stale worker late response cannot overwrite DELIVERY_UNKNOWN | WhatsApp & Outbox | `WhatsAppTestWorkerFencingAndRecoveryIT` | API/IT | **PASSED** | `mvnw clean verify` | Records NOTIFICATION_STALE_WORKER_IGNORED |
| #19 | Atomic last_reserved_attempt_seq increment before HTTP send | WhatsApp & Outbox | `WhatsAppEventDrivenWorkerIT` | API/IT | **PASSED** | `mvnw clean verify` | NOTIFICATION_ATTEMPT_RESERVED |
| #20 | Attempt sequence monotonic after mid-flight crash | WhatsApp & Outbox | `WhatsAppTestWorkerFencingAndRecoveryIT` | API/IT | **PASSED** | `mvnw clean verify` | Never reuses attempt_number |
| #21 | Admin manual retry reserves +1 sequence with confirmDuplicateRisk | WhatsApp & Outbox | `AdminNotificationMonitorAndRetryIT` | API/IT | **PASSED** | `mvnw clean verify` | Requires ROLE_ADMIN + reason |
| #22 | MOCK mode makes zero external HTTP calls | WhatsApp & Outbox | `WhatsAppWebhookMockModeIT;NotificationReadAndOutboxMockIT` | API/IT | **PASSED** | `mvnw clean verify` | Verified with WireMock |
| #23 | MOCK mode inserts zero notification_delivery_attempts rows | WhatsApp & Outbox | `PaymentNotificationOutboxIT;PaymentWhatsappTestModeOutboxIT` | API/IT | **PASSED** | `mvnw clean verify` | CHECK delivery_mode IN (TEST LIVE) |
| #24 | Frozen tier-price integrity across show/seat/checkout/payment | Frontend & Pricing | `ShowAndSeatLayoutIT;seatSelectionAndCheckout.test.tsx` | API/UI | **PASSED** | `mvnw clean verify;vitest` | Frozen show_seats.price preserved |
| #25 | DB convenience fee formula boundary suite | Frontend & Pricing | `PricingServiceTest;ConstraintCatalogIT` | Unit/DB | **PASSED** | `mvnw clean verify` | LEAST(ROUND(subtotal*0.10 |
| #26 | Capacitor 8 debug vs release mixed-content & CORS separation | Android / Capacitor | `capacitorMobile.test.tsx;verify-android-config.test.ts` | Unit/Static | **PASSED** | `vitest` | Verified on emulator-5554 too |
| #27 | Release APK enforces HTTPS-only & zero secrets | Android / Capacitor | `verify-android-config.test.ts;android:release:check` | Static/Build | **PASSED** | `android:release:check;assembleRelease` | app-release-unsigned.apk built |
| #28 | Target stack dependency compatibility context load | Stack & Auth | `DependencyCompatibilityTest;ContextLoadsTest` | Unit/Slice | **PASSED** | `mvnw clean verify` | Spring Boot 4.2.0 / Flyway 12.11.0 / Java 21 |
| #29 | Dev profile activates DemoTicketBootstrapRunner | Dev Seed & Auth | `RunnerIT` | IT | **PASSED** | `mvnw clean verify` | Skipped in prod |
| #30 | Retained core discovery/booking/admin 19-module smoke checks | Frontend & E2E | `e2e/01..07;routingAndGuards.test.tsx` | E2E/UI | **PASSED** | `playwright;vitest` | 3/3 E2E runs passed |
| #31 | 10-step Payment SUCCESS -> CONFIRMED -> BOOKED -> ACTIVE ticket order | Payment Order | `PaymentAtomicityAndOrderIT` | API/IT | **PASSED** | `mvnw clean verify` | Passes trg_tickets_protect_lifecycle |
| #32 | Reject premature ACTIVE ticket INSERT while HOLD or unpaid | Payment Order | `PaymentAtomicityAndOrderIT;TriggersAndLifecycleIT` | DB/IT | **PASSED** | `mvnw clean verify` | Trigger rejects premature insert |
| #33 | Induced ticket insert failure rolls back entire 10-step settlement | Payment Order | `PaymentAtomicityAndOrderIT` | API/IT | **PASSED** | `mvnw clean verify` | Atomic rollback verified |
| #34 | Full 10-step flow retains hold_expires_at & creates Outbox notification | Payment Order | `PaymentAtomicityAndOrderIT` | API/IT | **PASSED** | `mvnw clean verify` | Outbox row created |
| #35 | Dev bootstrap creates verifiable QR tickets via APP_TICKET_HMAC_KEYS | Dev Seed & Auth | `RunnerIT` | IT | **PASSED** | `mvnw clean verify` | Idempotent across restarts |
| #36 | cinepulse_app cannot INSERT/UPDATE/DELETE roles | DB Role Isolation | `GrantMatrixIT` | DB/IT | **PASSED** | `mvnw clean verify` | SQLSTATE 42501 |
| #37 | cinepulse_app cannot directly UPDATE users.role_id | DB Role Isolation | `GrantMatrixIT` | DB/IT | **PASSED** | `mvnw clean verify` | SQLSTATE 42501 |
| #38 | cinepulse_app cannot UPDATE users.email/id/created_at or DELETE users | DB Role Isolation | `GrantMatrixIT` | DB/IT | **PASSED** | `mvnw clean verify` | SQLSTATE 42501 |
| #39 | ROLE_USER calling PATCH /admin/users/{id}/role returns 403 | RBAC & Security | `AuthorizationMatrixIT;JwtInvalidationAndAdminUsersIT` | API/IT | **PASSED** | `mvnw clean verify` | RBAC enforced |
| #40 | PUT /users/me ignores/rejects role/roleId/isActive/email tamper | RBAC & Security | `SecurityRegressionIT;ProfileAndPasswordResetIT` | API/IT | **PASSED** | `mvnw clean verify` | 400 UNKNOWN_PROPERTY / immutable |
| #41 | ROLE_ADMIN role change uses cinepulse_role_manager + audit_logs | RBAC & Security | `RoleManagerFunctionIT;JwtInvalidationAndAdminUsersIT` | API/IT | **PASSED** | `mvnw clean verify` | ADMIN_USER_ROLE_CHANGE logged |
| #42 | ROLE_ADMIN self-role edit/invalid role/missing target fails cleanly | RBAC & Security | `RoleManagerFunctionIT;JwtInvalidationAndAdminUsersIT` | API/IT | **PASSED** | `mvnw clean verify` | 400/403/404 returned |
| #43 | Schema grant audit confirms 5-tier coverage across 30 tables (part 1) | DB Role Isolation | `GrantMatrixIT` | DB/IT | **PASSED** | `mvnw clean verify` | 19+4+2+4+1 = 30 tables |
| #44 | Schema grant audit confirms cinepulse_role_manager adds zero table grants | DB Role Isolation | `GrantMatrixIT` | DB/IT | **PASSED** | `mvnw clean verify` | Zero table grants on role_manager |
| #45 | cinepulse_app fails SELECT fn_admin_change_user_role with 42501 | DB Role Isolation | `FunctionInventoryAndAclIT` | DB/IT | **PASSED** | `mvnw clean verify` | SQLSTATE 42501 |
| #46 | pg_proc.proacl shows zero PUBLIC EXECUTE on functions | DB Role Isolation | `FunctionInventoryAndAclIT` | DB/IT | **PASSED** | `mvnw clean verify` | grantee = 0 absent |
| #47 | ROLE_USER calling PATCH /admin/users/{id}/role forbidden (API) | RBAC & Security | `AuthorizationMatrixIT` | API/IT | **PASSED** | `mvnw clean verify` | 403 Forbidden |
| #48 | cinepulse_app cannot invoke fn_admin_change_user_role | DB Role Isolation | `FunctionInventoryAndAclIT` | DB/IT | **PASSED** | `mvnw clean verify` | SQLSTATE 42501 |
| #49 | PATCH /admin/users/{id}/role rejects actorAdminId in JSON body | RBAC & Security | `JwtInvalidationAndAdminUsersIT` | API/IT | **PASSED** | `mvnw clean verify` | Actor derived from SecurityContext |
| #50 | PATCH /admin/users/{id}/role binds actorAdminId from SecurityContext | RBAC & Security | `JwtInvalidationAndAdminUsersIT` | API/IT | **PASSED** | `mvnw clean verify` | Verified in audit_logs |
| #51 | Ordinary app connection cannot impersonate admin via actor ID param | DB Role Isolation | `RoleManagerFunctionIT` | DB/API/IT | **PASSED** | `mvnw clean verify` | Principal isolation verified |
| #52 | Only dedicated cinepulse_role_manager executes fn_admin_change_user_role | DB Role Isolation | `RoleManagerFunctionIT` | DB/IT | **PASSED** | `mvnw clean verify` | Verified |
| #53 | fn_admin_change_user_role rejects invalid roles/inactive admins/self-edits | DB Role Isolation | `RoleManagerFunctionIT` | DB/IT | **PASSED** | `mvnw clean verify` | All invalid paths rejected |
| #54 | Authorized role change increments authz_version & logs audit_logs | DB Role Isolation | `RoleManagerFunctionIT;JwtInvalidationAndAdminUsersIT` | DB/API/IT | **PASSED** | `mvnw clean verify` | Verified |
| #55 | cinepulse_role_manager holds zero direct table/sequence/trigger rights | DB Role Isolation | `GrantMatrixIT` | DB/IT | **PASSED** | `mvnw clean verify` | Verified |
| #56 | Ordinary customer/admin flows operate cleanly on cinepulse_app | DB Role Isolation | `ApiSmokeIT;e2e/01..03` | API/E2E | **PASSED** | `mvnw clean verify;playwright` | Verified end-to-end |
| #57 | Deny direct INSERT on users by cinepulse_app | Controlled Registration | `GrantMatrixIT` | DB/IT | **PASSED** | `mvnw clean verify` | SQLSTATE 42501 |
| #58 | Deny direct ADMIN account creation via cinepulse_app | Controlled Registration | `GrantMatrixIT` | DB/IT | **PASSED** | `mvnw clean verify` | 42501 on users & users_id_seq |
| #59 | Reject caller-selected role IDs via fn_register_customer | Controlled Registration | `RegistrationFunctionIT;SecurityRegressionIT` | DB/API/IT | **PASSED** | `mvnw clean verify` | Signature & DTO reject roleId |
| #60 | Reject caller-selected PK IDs during registration | Controlled Registration | `RegistrationFunctionIT;SecurityRegressionIT` | DB/API/IT | **PASSED** | `mvnw clean verify` | Sequence internal only |
| #61 | Verify fn_register_customer always assigns canonical USER role | Controlled Registration | `RegistrationFunctionIT` | DB/IT | **PASSED** | `mvnw clean verify` | USER role + BCrypt-12 guard |
| #62 | Block privilege escalation via extra registration body fields | Controlled Registration | `SecurityRegressionIT;AuthWebCookieAndCsrfIT` | API/IT | **PASSED** | `mvnw clean verify` | 400/USER role enforced |
| #63 | Verify normal customer self-registration flow (201 Created) | Controlled Registration | `AuthWebCookieAndCsrfIT;e2e/01-discovery-and-auth` | API/E2E | **PASSED** | `mvnw clean verify;playwright` | Verified |
| #64 | Verify duplicate email registration conflict handling (409) | Controlled Registration | `AuthWebCookieAndCsrfIT` | API/IT | **PASSED** | `mvnw clean verify` | Case-insensitive 409 Conflict |
| #65 | Verify unauthorized principals & PUBLIC lack EXECUTE on fn_register_customer | Controlled Registration | `FunctionInventoryAndAclIT` | DB/IT | **PASSED** | `mvnw clean verify` | SQLSTATE 42501 |
| #66 | Verify dev admin & seed provisioning via cinepulse_migrator | Controlled Registration | `DevSeedMigrationIT` | DB/IT | **PASSED** | `mvnw clean verify` | V1+V2+V100 clean |
| #67 | Confirm cinepulse_role_manager remains functional post-hardening | Controlled Registration | `RoleManagerFunctionIT` | DB/IT | **PASSED** | `mvnw clean verify` | Verified |
| #68 | Confirm customer & admin core workflows work under 5-tier grants | Controlled Registration | `ApiSmokeIT;CatalogAdminCrudIT` | API/IT | **PASSED** | `mvnw clean verify` | Verified |
| #69 | Verify vw_city_show_schedule executes with security_invoker=true | Controlled Registration | `ViewIT` | DB/IT | **PASSED** | `mvnw clean verify` | role_manager gets 42501; app succeeds |
| #70 | Protect bookings.coupon_id with ON DELETE RESTRICT & composite FK | Coupon & Financial | `CouponFlowAndRaceIT;ConstraintCatalogIT` | DB/IT | **PASSED** | `mvnw clean verify` | 409 / FK violation |
| #71 | Verify admin show/booking zero-amount cancellation consistency | Coupon & Financial | `RefundFailureRetryAndShowCancelIsolationIT` | API/IT | **PASSED** | `mvnw clean verify` | Zero positive refund row created |
| #72 | Reconcile SENT/DELIVERED/READ received before wamid save | WhatsApp Reconciliation | `WhatsAppReconciliationMatrixAndConcurrencyIT` | API/IT | **PASSED** | `mvnw clean verify` | Sequential replay verified |
| #73 | Deterministically order multiple unapplied webhook events | WhatsApp Reconciliation | `WhatsAppReconciliationMatrixAndConcurrencyIT` | API/IT | **PASSED** | `mvnw clean verify` | Ordered by provider_event_at/id |
| #74 | Mark strictly ONE event reconciled per processing step (LIMIT 1) | WhatsApp Reconciliation | `WhatsAppReconciliationMatrixAndConcurrencyIT` | API/IT | **PASSED** | `mvnw clean verify` | WA_RECONCILED:<key> single-row |
| #75 | Enforce idempotent duplicate webhook receipt & reconciliation | WhatsApp Reconciliation | `WhatsAppReconciliationMatrixAndConcurrencyIT` | API/IT | **PASSED** | `mvnw clean verify` | 200 OK no double transition |
| #76 | Prevent out-of-order/contradictory FAILED from downgrading DELIVERED/READ | WhatsApp Reconciliation | `WhatsAppReconciliationMatrixAndConcurrencyIT` | API/IT | **PASSED** | `mvnw clean verify` | WHATSAPP_WEBHOOK_IGNORED logged |
| #77 | Handle older event arriving after READ | WhatsApp Reconciliation | `WhatsAppReconciliationMatrixAndConcurrencyIT` | API/IT | **PASSED** | `mvnw clean verify` | READ preserved |
| #78 | Prevent concurrent reconcilers from double-applying one event | WhatsApp Reconciliation | `WhatsAppReconciliationMatrixAndConcurrencyIT` | API/IT | **PASSED** | `mvnw clean verify` | FOR UPDATE SKIP LOCKED |
| #79 | Safe interaction between reconciler and stale-worker late wamid | WhatsApp Reconciliation | `WhatsAppTestWorkerFencingAndRecoveryIT` | API/IT | **PASSED** | `mvnw clean verify` | Recovers via webhook |
| #80 | Roll back reconciliation cleanly if UPDATE notifications fails | WhatsApp Reconciliation | `WhatsAppReconciliationMatrixAndConcurrencyIT` | DB/IT | **PASSED** | `mvnw clean verify` | WA_RECONCILED not written |
| #81 | Handle unknown wamid or unrecognized status safely | WhatsApp Reconciliation | `WhatsAppReconciliationMatrixAndConcurrencyIT` | API/IT | **PASSED** | `mvnw clean verify` | No booking/payment mutation |
| #82 | Break equal provider_event_at timestamp ties deterministically | WhatsApp Reconciliation | `WhatsAppReconciliationMatrixAndConcurrencyIT` | API/IT | **PASSED** | `mvnw clean verify` | Broken by audit_logs.id ASC |
| #83 | Verify pg_proc.proacl zero PUBLIC execution across all 9 functions | DB Function ACLs | `FunctionInventoryAndAclIT` | DB/IT | **PASSED** | `mvnw clean verify` | All 9 functions verified |
| #84 | Verify ALTER DEFAULT PRIVILEGES locks down newly created functions | DB Function ACLs | `FunctionInventoryAndAclIT` | DB/IT | **PASSED** | `mvnw clean verify` | Zero default grants |
| #85 | Confirm trigger functions cannot be called directly by cinepulse_app | DB Trigger Lockdown | `FunctionInventoryAndAclIT` | DB/IT | **PASSED** | `mvnw clean verify` | 42501 direct; DML succeeds |
| #86 | Verify unprivileged login cannot invoke any callable security function | DB Function ACLs | `FunctionInventoryAndAclIT` | DB/IT | **PASSED** | `mvnw clean verify` | 42501 on all 3 functions |
| #87 | Confirm valid ADMIN JWT accesses /admin/** before demotion | JWT Invalidation | `JwtInvalidationAndAdminUsersIT` | API/IT | **PASSED** | `mvnw clean verify` | 200 OK |
| #88 | Confirm demotion increments authz_version & revokes refresh tokens | JWT Invalidation | `JwtInvalidationAndAdminUsersIT` | API/IT | **PASSED** | `mvnw clean verify` | Redis evicted + version bumped |
| #89 | Immediately reject pre-demotion ADMIN JWT (<15m) after demotion | JWT Invalidation | `JwtInvalidationAndAdminUsersIT;e2e/03-admin-operations` | API/E2E | **PASSED** | `mvnw clean verify;playwright` | 401/403 immediate |
| #90 | Allow demoted user fresh USER access after re-authentication | JWT Invalidation | `JwtInvalidationAndAdminUsersIT` | API/IT | **PASSED** | `mvnw clean verify` | 200 user / 403 admin |
| #91 | Immediately reject existing access & refresh tokens of deactivated user | JWT Invalidation | `JwtInvalidationAndAdminUsersIT;e2e/03-admin-operations` | API/E2E | **PASSED** | `mvnw clean verify;playwright` | 401/403 immediate |
| #92 | Enforce token re-issuance rules on account reactivation | JWT Invalidation | `JwtInvalidationAndAdminUsersIT` | API/IT | **PASSED** | `mvnw clean verify` | Old ver rejected; fresh succeeds |
| #93 | Handle simultaneous role change and in-flight admin API request safely | JWT Invalidation | `JwtInvalidationAndAdminUsersIT` | API/IT | **PASSED** | `mvnw clean verify` | Race-safe eviction |
| #94 | Confirm dev profile runs common + dev seed migrations completely | Flyway Migration | `DevSeedMigrationIT` | DB/IT | **PASSED** | `mvnw clean verify` | V1+V2+V100 seeded |
| #95 | Guarantee prod never creates fixed demo admin/customer accounts | Flyway Migration | `ProdIsolationIT;ReferenceDataIT` | DB/IT | **PASSED** | `mvnw clean verify` | 0 demo users in prod |
| #96 | Guarantee prod creates zero sample bookings or mock payments | Flyway Migration | `ProdIsolationIT;ReferenceDataIT` | DB/IT | **PASSED** | `mvnw clean verify` | 0 transactional rows in prod |
| #97 | Confirm repeated dev restarts preserve Flyway history & idempotency | Flyway Migration | `RunnerIT` | DB/IT | **PASSED** | `mvnw clean verify` | Idempotent across 2 restarts |
| #98 | Verify DemoTicketBootstrapRunner skipped when prod profile active | Seed Profile Guard | `ProdIsolationIT` | IT | **PASSED** | `mvnw clean verify` | Bean absent on prod |
| #99 | Prevent deadlock between PaymentService & fn_release_expired_holds | Concurrency / Lock Order | `HoldExpiryAndConcurrencyIT` | API/IT | **PASSED** | `mvnw clean verify` | Zero 40P01 deadlocks |
| #100 | Handle cancellation racing with multi-instance sweeper SKIP LOCKED | Concurrency / Lock Order | `HoldExpiryAndConcurrencyIT;SystemConcurrencyAndConsistencyIT` | API/IT | **PASSED** | `mvnw clean verify` | Zero double transitions |
| #101 | Serialize two hold attempts racing to reclaim an expired HOLD seat | Concurrency / Lock Order | `HoldExpiryAndConcurrencyIT` | API/IT | **PASSED** | `mvnw clean verify` | Exact 1 winner + 409 |
| #102 | Verify fn_release_expired_holds returns exact 5 typed columns | SQL-to-Java Contract | `BookingHoldAndSchedulerIT` | DB/IT | **PASSED** | `mvnw clean verify` | 5-column contract + Redis DEL |
| #103 | Handle expired booking with zero held seats cleanly in scheduler | SQL-to-Java Contract | `BookingHoldAndSchedulerIT` | DB/IT | **PASSED** | `mvnw clean verify` | Null-safe Redis cleanup |
| #104 | Block concurrent actor demotion/deactivation race inside role fn | Role-Change Concurrency | `RoleManagerFunctionIT` | DB/IT | **PASSED** | `mvnw clean verify` | Ascending id lock order |
| #105 | Prevent deadlocks during reciprocal concurrent admin operations | Role-Change Concurrency | `RoleManagerFunctionIT` | DB/IT | **PASSED** | `mvnw clean verify` | LEAST/GREATEST lock order |
| #106 | Serialize two admins concurrently targeting same user | Role-Change Concurrency | `RoleManagerFunctionIT` | DB/IT | **PASSED** | `mvnw clean verify` | authz_version increments twice |
| #107 | Verify first-boot scram-sha-256 provisioning & password mismatch | DB Provisioning | `InitScriptIT;CredentialsIT` | DB/IT | **PASSED** | `mvnw clean verify` | Fast-fail with zero secret leak |
| #108 | Enforce exact BCrypt cost-12 regex in fn_register_customer | BCrypt Policy | `RegistrationFunctionIT` | DB/IT | **PASSED** | `mvnw clean verify` | Cost 10/13/malformed rejected |
| #109 | Verify full register -> login round-trip with BCrypt-12 encoder | BCrypt Policy | `AuthWebCookieAndCsrfIT` | API/IT | **PASSED** | `mvnw clean verify` | 201 -> 200 JWT ver=1 USER |
| #110 | Reject invalid or backward bookings.status transitions | Booking Lifecycle | `Section88IntegrityIT` | DB/IT | **PASSED** | `mvnw clean verify` | Trigger enforces transition graph |
| #111 | Block booking confirmation without settled SUCCESS payment | Booking Lifecycle | `Section88IntegrityIT` | DB/IT | **PASSED** | `mvnw clean verify` | Payment-before-confirmation enforced |
| #112 | Prevent financial mutation inside same HOLD transition UPDATE | Booking Financial | `Section88IntegrityIT` | DB/IT | **PASSED** | `mvnw clean verify` | Snapshot immutable |
| #113 | Enforce permitted show_seats transitions & booking/user coupling | Seat Lifecycle | `Section88IntegrityIT` | DB/IT | **PASSED** | `mvnw clean verify` | Trigger & ownership checks |
| #114 | Verify atomic seat release & zero corruption under multi-thread load | Seat Concurrency | `SystemConcurrencyAndConsistencyIT;HoldExpiryAndConcurrencyIT` | API/IT | **PASSED** | `mvnw clean verify` | Zero orphan BOOKED seats |
| #115 | Enforce usage_limit & max_uses_per_user atomically under parallel load | Coupon Concurrency | `CouponFlowAndRaceIT` | API/IT | **PASSED** | `mvnw clean verify` | FOR UPDATE enforces quota |
| #116 | Enforce coupon_usage.coupon_id == bookings.coupon_id & used_count parity | Coupon Ledger | `Section88IntegrityIT;SystemConcurrencyAndConsistencyIT` | DB/IT | **PASSED** | `mvnw clean verify` | Zero coupon drift |
| #117 | Probe direct table DML bypass attempts against show_seats & coupons | Runtime Role Bypass | `Section88IntegrityIT;GrantMatrixIT` | DB/IT | **PASSED** | `mvnw clean verify` | Trigger guards block bypass |

