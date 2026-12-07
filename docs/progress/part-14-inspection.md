# Prompt #14 — Step 1 Inspection Report (Webhooks, Sequential Reconciliation & Admin Monitor)

## 1. Confirmed Absence of `fn_reconcile_next_whatsapp_webhook`
- Checked [V1__baseline.sql](file:///c:/Users/ankus/CinePulse/backend/src/main/resources/db/migration/common/V1__baseline.sql) (`Select-String 'fn_reconcile|reconcile'`): **0 matches**.
- Matches [decisions.md](file:///c:/Users/ankus/CinePulse/docs/progress/decisions.md) Prompt #4 open item `C13`: no SQL reconciliation function exists in V1, so `WhatsAppWebhookReconciler` is implemented cleanly in Java under `@Transactional(ISOLATION_READ_COMMITTED)` per event.

## 2. Existing Prompt #13 Notification Components & Hook Placeholder
Existing classes in `backend/src/main/java/com/cinepulse/notification`:
- [WebhookReconciliationTrigger.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/notification/WebhookReconciliationTrigger.java): `reconcileAfterWamid(long notificationId, String providerMessageId)`.
- [NoOpWebhookReconciliationTrigger.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/notification/NoOpWebhookReconciliationTrigger.java): temporary no-op `@Component` placeholder to be deleted/replaced in Step 3 by `WhatsAppWebhookReconciler`.
- [OutboxWorker.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/notification/OutboxWorker.java): invokes `reconciliationTrigger.reconcileAfterWamid(claimed.id(), sendResult.providerMessageId())` both after active fenced completion (`updated == 1`) and after stale worker observation (`NOTIFICATION_STALE_WORKER_IGNORED`, `updated == 0`).

## 3. `public.audit_logs` DDL Columns & Constraints for Webhook Events + Reconciliation Markers
From [V1__baseline.sql](file:///c:/Users/ankus/CinePulse/backend/src/main/resources/db/migration/common/V1__baseline.sql) (`388–402`, `469–473`) and [AuditLog.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/common/AuditLog.java):
- Group D (`cinepulse_app` holds `SELECT, INSERT` ONLY; no `UPDATE`, no `DELETE`).
- Relevant columns:
  - `id BIGSERIAL PRIMARY KEY`
  - `actor_user_id BIGINT REFERENCES users(id) ON DELETE RESTRICT` (`NULL` for incoming webhooks / system reconciler; non-null admin UID for `NOTIFICATION_ADMIN_RETRY`)
  - `action VARCHAR(64) NOT NULL`: `'WHATSAPP_WEBHOOK_EVENT'`, `'WHATSAPP_WEBHOOK_APPLIED'`, `'WHATSAPP_WEBHOOK_IGNORED'`, `'NOTIFICATION_ADMIN_RETRY'`
  - `entity_type VARCHAR(64) NOT NULL`: `'NOTIFICATION'` (or `'WHATSAPP_WEBHOOK'` before correlation)
  - `entity_id BIGINT`: correlated `notification_id` (`NULL` on raw pre-correlation `WHATSAPP_WEBHOOK_EVENT` rows; populated on `WHATSAPP_WEBHOOK_APPLIED` / `WHATSAPP_WEBHOOK_IGNORED` / `NOTIFICATION_ADMIN_RETRY`)
  - `provider_message_id VARCHAR(128)`: Meta `wamid`
  - `webhook_status VARCHAR(32)`: normalized Meta status (`SENT`, `DELIVERED`, `READ`, `FAILED`, or unrecognized e.g. `PAUSED`)
  - `provider_event_at TIMESTAMPTZ`: parsed from Meta `statuses[].timestamp`
  - `biz_opaque_ref VARCHAR(128)`: echoed `CP_NOTIF:<notificationId>:<attemptSeq>`
  - `event_dedup_key VARCHAR(128)` with `uq_al_dedup_key UNIQUE (event_dedup_key) WHERE event_dedup_key IS NOT NULL`:
    - Persisted webhook events use `"WA_EVT:" + sha256Hex(...)` (`71` chars)
    - Single-event reconciliation markers use `"WA_RECONCILED:" + eventDedupKey` (`85` chars when using `"WA_EVT:..."`, strictly `<= 128` chars)
  - `details TEXT`: sanitized JSON metadata (never raw webhook body, tokens, secrets, raw phone numbers, or raw `lease_token`s)
- Indexes used:
  - `uq_al_dedup_key ON audit_logs(event_dedup_key) WHERE event_dedup_key IS NOT NULL`
  - `idx_al_unmatched_wa ON audit_logs(provider_message_id, COALESCE(provider_event_at, created_at) ASC, id ASC) WHERE action = 'WHATSAPP_WEBHOOK_EVENT' AND provider_message_id IS NOT NULL`

## 4. Security, CORS & Rate Limiting Config Inspection
- [SecurityConfig.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/config/SecurityConfig.java): `/api/v1/webhooks/**` is `permitAll()` (signature verification must run in the webhook endpoint/filter before JSON parsing). `/api/v1/admin/**` requires `ROLE_ADMIN`.
- [CorsConfig.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/config/CorsConfig.java): `/api/v1/**` currently registers `corsAllowedOrigins`; must register an explicit empty `CorsConfiguration` for `/api/v1/webhooks/**` so browser CORS is disabled on webhook endpoints.
- [RateLimiter.java](file:///c:/Users/ankus/CinePulse/backend/src/main/java/com/cinepulse/common/RateLimiter.java): supports fail-open sliding-window per-IP rate limiting (`failClosed = false`).
