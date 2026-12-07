# Prompt #14.1 Addendum — Verbatim Spec Quotes & HTTP Outcome Classification

This document records the authoritative research specification quotes (`research/bms_dbms.txt`) classifying WhatsApp Cloud API delivery outcomes and explains the alignment of `MetaWhatsAppClient` to the specification.

---

## 1. Verbatim Specification Quotes

### Spec Section 9.5.2 — `Verified Official Meta WhatsApp Cloud API Research` (`research/bms_dbms.txt`, lines 2369)

> **Section 9.5.2, lines 2369:**
> `A 200 OK HTTP response returning wamid from POST /messages ONLY proves ACCEPTED_BY_PROVIDER (queued by Meta). ... Ambiguous failures (HTTP 5xx, post-write timeouts, mid-stream resets, pre-save crashes, expired SENDING leases) persist DELIVERY_UNKNOWN + is_auto_retry_safe = FALSE; only proven non-acceptance errors (pre-connect failures / explicit HTTP 429) set is_auto_retry_safe = TRUE while retry_count < 3.`

### Spec Section 6 Module 9 — `Outbox Worker Completion & Fencing` (`research/bms_dbms.txt`, lines 581–586, 589)

> **Section 6, line 581:**
> `Every worker outcome update (ACCEPTED_BY_PROVIDER, FAILED, DELIVERY_UNKNOWN, etc.) executes conditionally with all 4 fencing predicates: WHERE id = :notificationId AND status = 'SENDING' AND lease_token = :workerLeaseToken AND locked_until >= NOW(), clearing locked_by = NULL, locked_until = NULL, and lease_token = NULL on commit.`

> **Section 6, line 585:**
> `Claim SQL enforces n.delivery_mode = :activeWhatsappMode ('TEST') alongside (status = 'QUEUED' OR (status = 'FAILED' AND is_auto_retry_safe = TRUE AND retry_count < 3 AND next_retry_at <= NOW())) using FOR UPDATE OF n SKIP LOCKED, issuing per-claim lease_token = gen_random_uuid().`

### Spec Section 10 Flow 3 — `Admin Notification Monitoring` (`research/bms_dbms.txt`, line 2419)

> **Section 10, line 2419:**
> `Inspects ... Failed/Ambiguous Notifications (DELIVERY_UNKNOWN from HTTP 5xx/timeouts/fenced expired SENDING lease recovery)`

---

## 2. Classification Comparison Table (Before vs. After Fix A)

| Provider HTTP / Transport Outcome | Before Fix A (Prompt #13 Override) | After Fix A (Aligned to Spec Section 9.5.2 & 10) |
|---|---|---|
| `HTTP 2xx` with `messages[0].id` (`wamid`) | `ACCEPTED_BY_PROVIDER`, `is_auto_retry_safe = FALSE` | `ACCEPTED_BY_PROVIDER`, `is_auto_retry_safe = FALSE` |
| `HTTP 2xx` missing `wamid` / empty response | `DELIVERY_UNKNOWN`, `is_auto_retry_safe = FALSE` | `DELIVERY_UNKNOWN`, `is_auto_retry_safe = FALSE` |
| `HTTP 429` (Rate limit — explicit non-acceptance) | `FAILED`, `is_auto_retry_safe = TRUE` (`retry_count < 3`) | `FAILED`, `is_auto_retry_safe = TRUE` (`retry_count < 3`, backoff `1m, 5m, 15m`) |
| **HTTP `5xx` (e.g. `500`, `502`, `503`)** | **`FAILED`, `is_auto_retry_safe = TRUE`** *(deviation)* | **`DELIVERY_UNKNOWN`, `is_auto_retry_safe = FALSE`** *(no auto-retry; requires admin `confirmDuplicateRisk = true`)* |
| `HTTP 4xx` (non-`429`, e.g. `400`, `401`, `403`, `404`) | `FAILED`, `is_auto_retry_safe = FALSE` | `FAILED`, `is_auto_retry_safe = FALSE` |
| Connect failure / connect timeout / DNS unresolved (request never sent) | `FAILED`, `is_auto_retry_safe = TRUE` (`retry_count < 3`) | `FAILED`, `is_auto_retry_safe = TRUE` (`retry_count < 3`, backoff `1m, 5m, 15m`) |
| Post-write read timeout / mid-stream network I/O error | `DELIVERY_UNKNOWN`, `is_auto_retry_safe = FALSE` | `DELIVERY_UNKNOWN`, `is_auto_retry_safe = FALSE` |
