# Prompt #13 — Step 1 Inspection Report (`notifications`, `notification_delivery_attempts`, `audit_logs`)

## 1. Exact DDL & Constraints (`backend/src/main/resources/db/migration/common/V1__baseline.sql`)

### 1.1 `public.notifications` (Table #29 — Group B `cinepulse_app`: `SELECT, INSERT, UPDATE`; `NO DELETE`)
| Column | Type / Default | Constraints / Notes |
|---|---|---|
| `id` | `BIGSERIAL PRIMARY KEY` | Sequence `notifications_id_seq` granted to `cinepulse_app` |
| `user_id` | `BIGINT NOT NULL` | `REFERENCES users(id) ON DELETE RESTRICT ON UPDATE CASCADE` |
| `booking_id` | `BIGINT` | `REFERENCES bookings(id) ON DELETE RESTRICT ON UPDATE CASCADE` |
| `event_type` | `VARCHAR(32) NOT NULL` | `CHECK IN ('BOOKING_CONFIRMED', 'BOOKING_CANCELLED', 'REFUND_PROCESSED', 'HOLD_EXPIRED')` |
| `channel` | `VARCHAR(16) NOT NULL` | `CHECK IN ('IN_APP', 'WHATSAPP')` |
| `delivery_mode` | `VARCHAR(16) NOT NULL DEFAULT 'MOCK'` | `CHECK IN ('MOCK', 'TEST', 'LIVE')` |
| `destination_masked` | `VARCHAR(32)` | Masked E.164 phone e.g. `+91******3210` |
| `template_name` | `VARCHAR(64)` | e.g. `cinepulse_booking_confirmed_v1` |
| `rendered_message` | `TEXT NOT NULL` | Personalized copy without URLs/QR payloads/secrets |
| `idempotency_key` | `VARCHAR(80) NOT NULL UNIQUE` | `BOOKING_CONFIRMED:<bookingId>:IN_APP` / `:WHATSAPP` |
| `in_app_read` | `BOOLEAN NOT NULL DEFAULT FALSE` | Customer mark-read flag (validated for `IN_APP`) |
| `status` | `VARCHAR(24) NOT NULL` | `CHECK IN ('PENDING', 'MOCK_GENERATED', 'QUEUED', 'SENDING', 'ACCEPTED_BY_PROVIDER', 'SENT', 'DELIVERED', 'READ', 'FAILED', 'DELIVERY_UNKNOWN', 'SKIPPED_NO_CONSENT', 'UNAVAILABLE')` |
| `is_auto_retry_safe` | `BOOLEAN NOT NULL DEFAULT FALSE` | `chk_notif_retry_safety`: `(status <> 'DELIVERY_UNKNOWN') OR (is_auto_retry_safe = FALSE)` |
| `provider_message_id` | `VARCHAR(128)` | Meta `wamid` returned on `200 OK` |
| `last_reserved_attempt_seq` | `INT NOT NULL DEFAULT 0` | `CHECK (last_reserved_attempt_seq >= 0)`; monotonic pre-HTTP attempt reservation counter |
| `retry_count` | `INT NOT NULL DEFAULT 0` | `CHECK (retry_count >= 0)`; auto-retry counter (`< 3`) |
| `locked_by` | `VARCHAR(64)` | Worker instance ID while `status = 'SENDING'` |
| `locked_until` | `TIMESTAMPTZ` | Lease deadline (`NOW() + 120s`) while `status = 'SENDING'` |
| `lease_token` | `UUID` | Per-claim fencing token (`chk_notif_lease`: non-null when `status = 'SENDING'`) |
| `next_retry_at` | `TIMESTAMPTZ` | Backoff window (`1m`, `5m`, `15m`) |
| `failure_reason` | `TEXT` | Sanitized non-secret failure/ambiguity summary |
| `created_at` | `TIMESTAMPTZ NOT NULL DEFAULT NOW()` | Outbox row creation time |
| `updated_at` | `TIMESTAMPTZ NOT NULL DEFAULT NOW()` | Last status/lease update time |
| `sent_at` | `TIMESTAMPTZ` | Set when `SENT`/`ACCEPTED_BY_PROVIDER`? (Prompt #13 sets `sent_at` when provider/webhook reaches `SENT` or leaves `sent_at` if provider accepted — wait: align with `PaymentDto`/`NotificationDto` & Prompt #14!) |
| `delivered_at` | `TIMESTAMPTZ` | Set on `DELIVERED` (`IN_APP` immediately at outbox insert) |

Indexes on `notifications`:
- `idx_notif_user_created ON notifications(user_id, created_at DESC)`
- `idx_notif_outbox_claim ON notifications(delivery_mode, status, is_auto_retry_safe, next_retry_at) WHERE channel = 'WHATSAPP' AND status IN ('QUEUED', 'FAILED')`
- `idx_notif_sending_lease_exp ON notifications(locked_until) WHERE status = 'SENDING'`
- `idx_notif_provider_id ON notifications(provider_message_id) WHERE provider_message_id IS NOT NULL`

### 1.2 `public.notification_delivery_attempts` (Table #30 — Group D `cinepulse_app`: Append-Only `SELECT, INSERT`; `NO UPDATE/DELETE`)
| Column | Type / Default | Constraints / Notes |
|---|---|---|
| `id` | `BIGSERIAL PRIMARY KEY` | Sequence `notification_delivery_attempts_id_seq` granted to `cinepulse_app` |
| `notification_id` | `BIGINT NOT NULL` | `REFERENCES notifications(id) ON DELETE RESTRICT ON UPDATE CASCADE` |
| `attempt_number` | `INT NOT NULL` | `CHECK (attempt_number > 0)`, `UNIQUE (notification_id, attempt_number)` |
| `delivery_mode` | `VARCHAR(16) NOT NULL` | `CHECK IN ('TEST', 'LIVE')` (explicitly blocks `'MOCK'`) |
| `http_status` | `INT` | Nullable if connect/network failure or pre-HTTP crash |
| `provider_status` | `VARCHAR(32)` | e.g. `accepted`, `failed`, `timeout` |
| `provider_message_id` | `VARCHAR(128)` | Meta `wamid` if returned |
| `error_code` | `VARCHAR(64)` | e.g. Meta error code or `HTTP_429`, `READ_TIMEOUT`, `CONNECT_FAILED` |
| `error_detail` | `TEXT` | Sanitized error detail (never secrets/raw phones) |
| `attempted_at` | `TIMESTAMPTZ NOT NULL DEFAULT NOW()` | Recorded timestamp |

### 1.3 `public.audit_logs` (Table #28 — Group D `cinepulse_app`: Append-Only `SELECT, INSERT`; `NO UPDATE/DELETE`)
| Column | Type / Default | Notes |
|---|---|---|
| `id` | `BIGSERIAL PRIMARY KEY` | `audit_logs_id_seq` granted to `cinepulse_app` |
| `actor_user_id` | `BIGINT` | `REFERENCES users(id) ON DELETE RESTRICT` (nullable for system workers) |
| `action` | `VARCHAR(64) NOT NULL` | Prompt #13 writes `NOTIFICATION_ATTEMPT_RESERVED`, `NOTIFICATION_STALE_WORKER_IGNORED`, `NOTIFICATION_SENDING_LEASE_EXPIRED` |
| `entity_type` | `VARCHAR(64) NOT NULL` | `'NOTIFICATION'` |
| `entity_id` | `BIGINT` | Target `notification_id` |
| `provider_message_id` | `VARCHAR(128)` | Optional Meta `wamid` (set on late stale worker observation / webhooks) |
| `webhook_status` | `VARCHAR(32)` | Prompt #14 webhooks |
| `provider_event_at` | `TIMESTAMPTZ` | Prompt #14 webhooks |
| `biz_opaque_ref` | `VARCHAR(128)` | `"CP_NOTIF:<notificationId>:<attemptSeq>"` |
| `event_dedup_key` | `VARCHAR(128)` | Unique partial index `uq_al_dedup_key` (`WHERE event_dedup_key IS NOT NULL`) |
| `details` | `TEXT` | Serialized non-secret JSON (never contains raw `lease_token`, tokens, secrets, or raw phones) |
| `created_at` | `TIMESTAMPTZ NOT NULL DEFAULT NOW()` | Event creation timestamp |

## 2. Existing Notification Package State & Required Updates

Existing files in `com.cinepulse.notification`:
- `BookingNotificationOutbox.java` — interface between `payment`/`admin` and `notification` (to preserve acyclic module DAG).
- `NotificationOutboxWriter.java` — `@Service` implementing `BookingNotificationOutbox`, currently inserts `IN_APP` (`DELIVERED`) + `WHATSAPP` (`MOCK_GENERATED` or `QUEUED`) inside booking confirmation transaction, and `BOOKING_CANCELLED` `IN_APP` on cancellation. Needs to publish `NotificationQueuedEvent` (via Spring `ApplicationEventPublisher`) when a `TEST`-mode `WHATSAPP` confirmation row is inserted as `QUEUED`.
- `Notification.java`, `NotificationChannel.java`, `NotificationEventType.java`, `NotificationStatus.java`, `NotificationDeliveryAttempt.java`, `NotificationRepository.java`, `NotificationDeliveryAttemptRepository.java`.
- Config dependencies: `AppProperties.Whatsapp` currently has 13 fields (with 4 direct constructor callers in unit tests); will add `writeTimeoutMs` (10s), `graphBaseUrl`, `workerEnabled`, `workerFixedDelayMs`, `leaseRecoveryEnabled`, `leaseRecoveryFixedDelayMs`, `retryBackoffMinutes` with a backward-compatible 13-arg delegating constructor.
- Existing `PaymentWhatsappTestModeOutboxIT` tests the un-dispatched `QUEUED` state immediately after `POST /payments/simulate`; it will explicitly set `cinepulse.whatsapp.worker-enabled=false` so background worker dispatch stays deterministic and separate from Prompt #11's outbox-creation test.
