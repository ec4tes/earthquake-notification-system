# Firestore Data Model and Index Strategy

**Project:** Earthquake Notification System  
**Issue:** #18 — Issue 16  
**Status:** Architecture proposal (documentation only)

## 1. Overview

This document defines the Firestore data model, deterministic document identifiers, duplicate-notification protection, execution history, retention/cleanup policy, indexes, and low-cost access patterns.

The application has two collections:

| Collection | Purpose | Document ID |
| --- | --- | --- |
| `notified_earthquakes` | Notification state and duplicate prevention | Deterministic ID derived from the earthquake |
| `job_executions` | Minimal summary of scheduled/manual checks | Firestore-generated random ID |

Design principles:

- Filter and deduplicate AFAD responses **before** accessing Firestore.
- Never scan the entire collection for duplicate detection.
- Favor a single-user, low-cost design without storing recipient identity or secrets.
- Treat Firestore and an external messaging service as **separate systems**: exactly-once message delivery cannot be guaranteed.
- Keep an explicit boundary between **decisions in this document** and **future implementation/configuration**.

## 2. `notified_earthquakes`

**Path:** `notified_earthquakes/{documentId}`

### 2.1 Deterministic document ID

The same canonical AFAD event must always map to the same Firestore document path.

**If AFAD supplies a nonblank event ID:**

1. Convert the ID to a string and trim leading/trailing whitespace.
2. If it matches `^[A-Za-z0-9_-]{1,256}$`, use `afad-{eventId}` (example: `afad-123456`).
3. Otherwise, use `afad-id-{sha256Hex(UTF8(trimmedEventId))}`. This avoids unsafe Firestore path characters, excessively long IDs, and ambiguous escaping.
4. A blank ID is treated as missing. Do **not** hash an empty ID.

**If AFAD event ID is missing:** use a canonical fingerprint:

- Source literal: `AFAD`.
- Event time: convert to UTC and format `yyyy-MM-dd'T'HH:mm:ss'Z'` (seconds precision). Do not use the server's local timezone.
- Latitude and longitude: round to **four** decimal places.
- Magnitude and depth in kilometers: round to **one** decimal place.
- Use `BigDecimal` decimal conversion with `RoundingMode.HALF_UP`; format with a dot decimal separator and fixed scale, including trailing zeros. Normalize negative zero to positive zero.
- Concatenate in the **exact order** below, with the ASCII pipe (`|`) separator, and hash the UTF-8 bytes with SHA-256. Encode the 32-byte digest as 64 lowercase hexadecimal characters.

```text
AFAD|2026-10-12T11:00:00Z|38.3500|38.3000|4.5|7.5
```

```text
Document ID = afad-fp-{lowercaseSha256Hex(canonicalString)}
```

All six source attributes must be present, finite, and valid before fingerprinting. If identity cannot be constructed reliably, **skip persistent notification claiming and log a sanitized identity error**; never substitute a random document ID. Reject invalid coordinates or numeric values rather than hashing placeholders. Source-provided event IDs take precedence over fingerprints.

**Known limitations:** fingerprint collisions are possible because measurements are rounded; updated location, magnitude, depth, or event time can change the fallback fingerprint and result in another notification. If the provider later adds an event ID, a previously fingerprinted event may obtain a different key. Cross-version compatibility requires keeping this canonicalization specification stable and versioning it if changed.

### 2.2 Document fields

| Field | Firestore type | Required | Meaning |
| --- | --- | --- | --- |
| `source` | string | Yes | `AFAD` |
| `sourceEventId` | string or null | Yes | Original, trimmed AFAD ID, or null |
| `eventTime` | timestamp | Yes | Earthquake occurrence time in UTC |
| `magnitude` | number | Yes | Reported magnitude |
| `status` | string | Yes | `PENDING`, `SENT`, or `FAILED` |
| `createdAt` | timestamp | Yes | Initial claim creation time |
| `notifiedAt` | timestamp or null | Yes | Time of confirmed successful sending |
| `expiresAt` | timestamp | Yes | Earliest permitted cleanup time; not a deletion guarantee |
| `attemptCount` | integer | Yes | Number of claimed send attempts, starting at 1 |
| `leaseUntil` | timestamp or null | Yes | End of the current attempt's ownership window |
| `claimToken` | string or null | Yes | Random, non-secret attempt identifier for conditional updates |
| `failureCategory` | string or null | No | Sanitized failure classification, never raw provider response |

Store no Telegram token, Chat ID, personal location, full notification text, or raw provider response. The earthquake's event coordinates are used transiently for filtering/fingerprinting; they are **not** stored in these documents.

### 2.3 State transitions

```text
                atomic create
  ABSENT --------------------------> PENDING
                                         |
                     provider confirms   | provider rejects / error
                              +----------+----------+
                              v                     v
                             SENT                 FAILED

  PENDING with expired lease / FAILED:
      eligible for an atomic reclaim only under an explicit retry policy
```

- `PENDING`: exactly one current attempt owns the claim while its lease is active.
- `SENT`: external API positively acknowledged sending; no further delivery attempt for the same ID during retention.
- `FAILED`: a sending error occurred. Its retry eligibility depends on whether non-delivery was **definite** or the delivery result was **uncertain**.
- A timeout, lost API response, process crash, or expired lease **does not** prove that the message was not delivered. Default policy: **do not automatically resend on uncertain outcomes**. Keep the record for diagnosis.
- Retry only **definitely unsent**, explicitly retryable failures, with a configured attempt cap/backoff. This issue defines the policy; retry orchestration belongs to a later implementation issue.
- Reclaim a retryable record using an atomic transaction that checks its state, lease, and attempt count, then replaces the `claimToken` and lease. Verify the current claim token in any later conditional state update so stale workers cannot overwrite newer attempts.
- Never hold a Firestore transaction open while calling the external messaging API.

### 2.4 Example document

The timestamps below are illustrative; in Firestore they are stored as native **Timestamp** values, not strings.

```json
{
  "source": "AFAD",
  "sourceEventId": "123456",
  "eventTime": "2026-10-12T11:00:00Z",
  "magnitude": 4.5,
  "status": "SENT",
  "createdAt": "2026-10-12T11:01:00Z",
  "notifiedAt": "2026-10-12T11:01:02Z",
  "expiresAt": "2026-11-11T11:01:02Z",
  "attemptCount": 1,
  "leaseUntil": null,
  "claimToken": null,
  "failureCategory": null
}
```

## 3. `job_executions`

**Path:** `job_executions/{autoId}`. Use Firestore-generated scattered IDs; independent executions do not require deterministic keys.

### 3.1 Document fields

| Field | Firestore type | Meaning |
| --- | --- | --- |
| `startedAt` | timestamp | Start time |
| `finishedAt` | timestamp or null | Completion time |
| `trigger` | string | `SCHEDULED` or `MANUAL` |
| `status` | string | `SUCCESS`, `PARTIAL`, or `FAILED` |
| `fetchedCount` | integer | AFAD events received |
| `candidateCount` | integer | Events remaining after filtering/deduplication |
| `notifiedCount` | integer | Confirmed successful sends |
| `skippedCount` | integer | Already-claimed or already-sent candidates skipped |
| `errorCount` | integer | Count of detected failures |
| `errorCode` | string or null | Sanitized summary category |
| `expiresAt` | timestamp | Time eligible for cleanup |

**Status meanings:** `SUCCESS` = completed without errors; `PARTIAL` = completed with recoverable errors; `FAILED` = primary operation did not complete.

### 3.2 Example document

The timestamps shown as ISO strings are examples only; persist native Firestore Timestamp values.

```json
{
  "startedAt": "2026-10-12T11:00:00Z",
  "finishedAt": "2026-10-12T11:00:02Z",
  "trigger": "SCHEDULED",
  "status": "SUCCESS",
  "fetchedCount": 20,
  "candidateCount": 3,
  "notifiedCount": 1,
  "skippedCount": 2,
  "errorCount": 0,
  "errorCode": null,
  "expiresAt": "2026-10-19T11:00:02Z"
}
```

Write **one small summary per execution at most**, and do not persist full AFAD payloads, sensitive error messages, stack traces, tokens, recipient identifiers, or notification bodies. A `job_executions` write failure must not undo or block notification delivery.

**Cost review:** one execution every minute produces up to **1,440 records/day**. This is not necessarily the preferred production policy. Before enabling production scheduling, evaluate retaining only failures or periodic aggregate summaries. Those alternatives would require an explicit change to the audit policy and schema.

## 4. Retention and cleanup

| Collection | Retention goal | Basis |
| --- | --- | --- |
| `notified_earthquakes` | 30 days | From confirmed notification time for `SENT`; nonterminal records kept until safely resolved |
| `job_executions` | 7 days | From execution completion (or its creation if incomplete) |

All `expiresAt` values are native Firestore Timestamp values. Expiration marks eligibility for deletion; **it is not immediate physical deletion**.

### 4.1 Notification safety invariant

The application must not rediscover and resend an event whose claim has been removed while that event is still eligible for a notification.

- The configured maximum earthquake event age must be **strictly less than 30 days**, with a practical safety margin.
- Do not delete a `PENDING` record with an active lease.
- Do not automatically delete unresolved/ambiguous `PENDING` or `FAILED` records solely because 30 days elapsed; first ensure the corresponding earthquake is outside the notification eligibility window and there is no active attempt. Records with ambiguous delivery status remain non-retryable while retained.
- When terminal records are cleaned, their event must already be too old to pass the earthquake age filter; if this invariant cannot be established, do not delete the record.
- On successful confirmation, set `expiresAt = notifiedAt + 30 days`. For unresolved states, keep `expiresAt` as a *review/cleanup eligibility* time rather than blindly deleting at that moment. Any cleanup must re-check status and event age.

### 4.2 Initial cleanup approach

The initial design uses a **separate scheduled cleanup job**, not Firestore managed TTL deletion. Managed TTL deletes require billing and are not covered by Firestore's free deletion quota.

For each collection, independently:

1. Query `expiresAt <= now`, ascending by `expiresAt`, with a bounded `limit`.
2. For `notified_earthquakes`, validate deletion eligibility, status, event age, and active lease before deletion; safely skip unresolved records.
3. Delete eligible documents in small batches with a maximum number of attempted deletions per run.
4. Record sanitized failures and retry cleanup at the next scheduled run; cleanup errors must not interrupt earthquake processing.

**Important:** If an ineligible record remains at the start of the expiration index, repeated limited queries may starve newer eligible documents. The implementation must address this (e.g., move unresolved records' `expiresAt` to a future review point, or use a bounded pagination strategy). Recheck conditions immediately before deletion to avoid races with claim updates.

Run cleanup approximately daily at first, not once per earthquake polling cycle. Cleanup queries and deletes still incur Firestore usage.

### 4.3 Possible future managed TTL

Managed Firestore TTL can replace custom deletion **only** after billing is explicitly approved **and** the application has a safe way to avoid automatic removal of unresolved claims. Managed TTL does not evaluate notification status or leases. If it is enabled, configure the TTL field on `expiresAt`, reconsider exemptions for unused indexes, and retire custom cleanup only after validating the new behavior.

## 5. Firestore index strategy

Document lookup by **document ID** does not require creating a separate field index. For the current queries, no composite indexes are required.

| Collection | Lookup/query | Required index |
| --- | --- | --- |
| `notified_earthquakes` | Exact document ID | Built-in document key lookup |
| `notified_earthquakes` | `expiresAt <= now` ordered ascending | Single-field `expiresAt` ascending |
| `job_executions` | `expiresAt <= now` ordered ascending | Single-field `expiresAt` ascending |

The cleanup query shape is:

```text
WHERE expiresAt <= currentTimestamp
ORDER BY expiresAt ASC
LIMIT configuredBatchSize
```

Disable unnecessary **single-field** indexes for other fields in these collections, including unused descending and array indexing modes, while preserving the required ascending `expiresAt` index. Include `attemptCount`, `leaseUntil`, `claimToken`, and `failureCategory` among fields that do not currently need standalone indexes. Index exemptions should be version-controlled through Firestore index configuration and validated against actual production queries.

If a later feature adds queries such as “list recent failed executions,” this index plan must be revisited. Do not add composite indexes speculatively. If managed TTL replaces custom cleanup and no application query uses `expiresAt`, its single-field index can be exempted after reviewing TTL/index configuration.

## 6. Optimized read/write and notification flow

### 6.1 Normal processing

1. Fetch AFAD events.
2. Apply distance, magnitude, age, and other business filters locally.
3. Deduplicate selected candidates in memory.
4. Generate the deterministic Firestore document ID for each candidate.
5. Try **atomic create** for a new `PENDING` claim. This avoids a mandatory pre-read on the usual new-event path.
6. If creation fails because the document exists, perform a **direct document read** to determine its state. Do not query the collection. If creation fails for another reason, treat it as an infrastructure error rather than assuming a duplicate.
7. Skip a `SENT` record; also skip active `PENDING` claims and ambiguous `FAILED` records. Reclaim a definitely-unsent retryable record only via an atomic transaction and an explicit retry policy.
8. Only the current claim owner calls the messaging provider.
9. On confirmed success, conditionally write `SENT`, `notifiedAt`, clear lease/claim token, and update `expiresAt`.
10. On failure, conditionally persist a sanitized state and outcome category. Handle ambiguous success as **unknown delivery**, not automatically retryable.
11. Separately write a bounded `job_executions` summary according to the configured logging policy.

### 6.2 Concurrency and failure guarantees

- Atomic create protects initial ownership across multiple job instances; an in-memory mutex is insufficient across instances.
- Lease expiry permits **considering** recovery, but never proves the messaging provider did not send a message.
- Conditional state updates must reject stale claim tokens. A process may still send after its lease expires; therefore lease ownership cannot deliver strict exactly-once semantics by itself.
- If Firestore is unavailable, fail closed for sending rather than bypassing duplicate protection.
- A successful provider response followed by a failed `SENT` write can leave a `PENDING` record despite delivered notification. Default handling is to avoid blind retransmission.
- External sending and Firestore updates cannot share one transaction. This is **best-effort duplicate prevention**, not an exactly-once delivery guarantee.

### 6.3 Cost controls

- Only touch Firestore for candidates that pass filters.
- Use document-key operations rather than scanning `notified_earthquakes` every minute.
- Keep documents minimal; omit raw AFAD payloads.
- Limit cleanup batch size and schedule frequency.
- Avoid extra writes for unchanged states.
- Review whether every minute needs an execution-history record.
- Monitor read/write/delete counts and index/storage growth; also consider the costs of the scheduler, runtime, networking, and any billing-enabled features.

## 7. Acceptance criteria and implementation checklist

- [x] Deterministic ID from AFAD event ID or documented SHA-256 fallback.
- [x] Exact canonical fingerprint field order, numeric precision, encoding, and timezone specified.
- [x] Minimal notification schema including attempt, lease, and claim fields.
- [x] Minimal execution-history schema with safe error classification.
- [x] No recipient identifiers, secrets, or personal coordinates persisted.
- [x] Document-key duplicate detection; no per-minute full collection scan.
- [x] Retention periods and status-aware cleanup rules defined.
- [x] Required single-field indexes identified; no initial composite indexes.
- [x] Concurrency, uncertain sends, and non-exactly-once guarantee documented.
- [ ] Implement Firestore repositories, index configuration, cleanup job, and integration tests in later issues.
- [ ] Validate canonical fingerprint with repeatable Java test vectors before shipping.
- [ ] Finalize runtime retry/backoff settings and budget guardrails before production.

**Scope note:** This issue produces an architecture document; it does not create a Firebase project, enable billing, provision indexes, or implement Firestore integration.
