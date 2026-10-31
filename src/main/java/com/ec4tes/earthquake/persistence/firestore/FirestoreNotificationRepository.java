package com.ec4tes.earthquake.persistence.firestore;

import com.ec4tes.earthquake.notification.repository.ClaimResult;
import com.ec4tes.earthquake.notification.repository.ClaimStatus;
import com.ec4tes.earthquake.notification.repository.NotificationClaimPolicy;
import com.ec4tes.earthquake.notification.repository.NotificationDeliveryOutcome;
import com.ec4tes.earthquake.notification.repository.NotificationRecord;
import com.ec4tes.earthquake.notification.repository.NotificationRepository;
import com.ec4tes.earthquake.notification.repository.NotificationStatus;
import com.ec4tes.earthquake.persistence.exception.FirestorePersistenceException;
import com.ec4tes.earthquake.persistence.firestore.config.FirestoreProperties;
import com.google.api.core.ApiFuture;
import com.google.api.gax.rpc.ApiException;
import com.google.cloud.Timestamp;
import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.WriteResult;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(prefix = "app.firestore", name = "enabled", havingValue = "true")
public class FirestoreNotificationRepository implements NotificationRepository {

  private static final String COLLECTION_NAME = "notified_earthquakes";

  private final Firestore firestore;
  private final FirestoreProperties properties;

  public FirestoreNotificationRepository(Firestore firestore, FirestoreProperties properties) {

    this.firestore = Objects.requireNonNull(firestore);

    this.properties = Objects.requireNonNull(properties);
  }

  // ---------------------------------------------------------
  // FIND BY ID
  // ---------------------------------------------------------

  @Override
  public Optional<NotificationRecord> findById(String documentId) {

    validateDocumentId(documentId);

    try {
      DocumentSnapshot document =
          firestore
              .collection(COLLECTION_NAME)
              .document(documentId)
              .get()
              .get(properties.operationTimeout().toMillis(), TimeUnit.MILLISECONDS);

      if (!document.exists()) {
        return Optional.empty();
      }

      return Optional.of(mapToNotificationRecord(document));

    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();

      throw new FirestorePersistenceException(
          "Interrupted while reading notification record", exception);

    } catch (TimeoutException exception) {
      throw new FirestorePersistenceException(
          "Timed out while reading notification record", exception);

    } catch (ExecutionException exception) {
      throw new FirestorePersistenceException("Failed to read notification record", exception);

    } catch (RuntimeException exception) {
      throw new FirestorePersistenceException(
          "Invalid notification record or Firestore read failure", exception);
    }
  }

  private NotificationRecord mapToNotificationRecord(DocumentSnapshot document) {

    String status = Objects.requireNonNull(document.getString("status"));

    Double magnitude = Objects.requireNonNull(document.getDouble("magnitude"));

    Long attemptCount = Objects.requireNonNull(document.getLong("attemptCount"));

    String outcomeValue = document.getString("deliveryOutcome");

    NotificationDeliveryOutcome outcome =
        outcomeValue == null ? null : NotificationDeliveryOutcome.valueOf(outcomeValue);

    return new NotificationRecord(
        document.getId(),
        Objects.requireNonNull(document.getString("source")),
        document.getString("sourceEventId"),
        toInstantRequired(document.getTimestamp("eventTime")),
        magnitude,
        NotificationStatus.valueOf(status),
        toInstantRequired(document.getTimestamp("createdAt")),
        toInstantNullable(document.getTimestamp("notifiedAt")),
        toInstantRequired(document.getTimestamp("expiresAt")),
        Math.toIntExact(attemptCount),
        toInstantNullable(document.getTimestamp("leaseUntil")),
        document.getString("claimToken"),
        outcome,
        toInstantNullable(document.getTimestamp("nextRetryAt")));
  }

  // ---------------------------------------------------------
  // LEGACY ATOMIC CREATE
  // ---------------------------------------------------------

  @Override
  public boolean tryClaim(NotificationRecord record) {

    validateInitialClaim(record);

    if (record.leaseUntil() == null) {
      throw new IllegalArgumentException("Initial claim must have a lease expiration");
    }

    Map<String, Object> data = initialClaimData(record, record.createdAt(), record.leaseUntil());

    try {
      ApiFuture<WriteResult> future =
          firestore.collection(COLLECTION_NAME).document(record.documentId()).create(data);

      future.get(properties.operationTimeout().toMillis(), TimeUnit.MILLISECONDS);

      return true;

    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();

      throw new FirestorePersistenceException("Interrupted while claiming notification", exception);

    } catch (TimeoutException exception) {
      throw new FirestorePersistenceException("Timed out while claiming notification", exception);

    } catch (ExecutionException exception) {
      if (isAlreadyExists(exception.getCause())) {
        return false;
      }

      throw new FirestorePersistenceException("Failed to claim notification", exception);

    } catch (RuntimeException exception) {
      throw new FirestorePersistenceException("Failed to claim notification", exception);
    }
  }

  // ---------------------------------------------------------
  // ATOMIC CLAIM AND RECOVERY
  // ---------------------------------------------------------

  @Override
  public ClaimResult claim(NotificationRecord record, NotificationClaimPolicy policy, Instant now) {

    validateInitialClaim(record);

    Objects.requireNonNull(policy, "Claim policy must not be null");

    Objects.requireNonNull(now, "Current time must not be null");

    if (!record.expiresAt().isAfter(now)) {
      throw new IllegalArgumentException("Claim must not be expired");
    }

    DocumentReference reference = getReference(record.documentId());

    try {
      return firestore
          .runTransaction(
              transaction -> {
                DocumentSnapshot snapshot = transaction.get(reference).get();

                // First claim: create a new document.
                if (!snapshot.exists()) {

                  transaction.create(
                      reference, initialClaimData(record, now, now.plus(policy.leaseDuration())));

                  return ClaimResult.acquired(record.claimToken());
                }

                NotificationStatus status =
                    NotificationStatus.valueOf(
                        Objects.requireNonNull(snapshot.getString("status")));

                // Sent notifications must never be reclaimed.
                if (status == NotificationStatus.SENT) {
                  return ClaimResult.rejected(ClaimStatus.ALREADY_SENT);
                }

                Long attempts = Objects.requireNonNull(snapshot.getLong("attemptCount"));

                if (attempts >= policy.maxAttempts()) {
                  return ClaimResult.rejected(ClaimStatus.RETRY_LIMIT_REACHED);
                }

                boolean reclaimAllowed = false;

                // Recover abandoned claims only when
                // sending was never marked as started.
                if (status == NotificationStatus.PENDING) {

                  Timestamp leaseUntil = snapshot.getTimestamp("leaseUntil");

                  if (leaseUntil == null) {
                    return ClaimResult.rejected(ClaimStatus.RETRY_NOT_ALLOWED);
                  }

                  if (toInstantRequired(leaseUntil).isAfter(now)) {

                    return ClaimResult.rejected(ClaimStatus.ALREADY_CLAIMED);
                  }

                  String outcome = snapshot.getString("deliveryOutcome");

                  reclaimAllowed = NotificationDeliveryOutcome.NOT_ATTEMPTED.name().equals(outcome);

                } else if (status == NotificationStatus.FAILED) {

                  String outcome = snapshot.getString("deliveryOutcome");

                  Timestamp nextRetryAt = snapshot.getTimestamp("nextRetryAt");

                  reclaimAllowed =
                      NotificationDeliveryOutcome.CONFIRMED_NOT_SENT.name().equals(outcome)
                          && nextRetryAt != null
                          && !toInstantRequired(nextRetryAt).isAfter(now);
                }

                if (!reclaimAllowed) {
                  return ClaimResult.rejected(ClaimStatus.RETRY_NOT_ALLOWED);
                }

                // A successful Firestore transaction is
                // required before any new sending attempt.
                Map<String, Object> updates = new HashMap<>();

                updates.put("status", NotificationStatus.PENDING.name());

                updates.put("attemptCount", Math.addExact(attempts, 1L));

                updates.put("claimToken", record.claimToken());

                updates.put("leaseUntil", toTimestamp(now.plus(policy.leaseDuration())));

                updates.put("deliveryOutcome", NotificationDeliveryOutcome.NOT_ATTEMPTED.name());

                updates.put("nextRetryAt", null);

                transaction.update(reference, updates);

                return ClaimResult.acquired(record.claimToken());
              })
          .get(properties.operationTimeout().toMillis(), TimeUnit.MILLISECONDS);

    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();

      throw new FirestorePersistenceException("Interrupted while claiming notification", exception);

    } catch (TimeoutException exception) {
      throw new FirestorePersistenceException("Timed out while claiming notification", exception);

    } catch (ExecutionException exception) {
      throw new FirestorePersistenceException("Failed to claim notification", exception);

    } catch (RuntimeException exception) {
      throw new FirestorePersistenceException("Failed to claim notification", exception);
    }
  }

  // ---------------------------------------------------------
  // MARK AS SENDING
  // ---------------------------------------------------------

  @Override
  public void markAsSending(String documentId, String claimToken) {

    validateDocumentId(documentId);
    validateClaimToken(claimToken);

    DocumentReference reference = getReference(documentId);

    try {
      firestore
          .runTransaction(
              transaction -> {
                DocumentSnapshot document = transaction.get(reference).get();

                validateClaimOwnership(document, claimToken);

                NotificationStatus status = getStatus(document);

                if (status != NotificationStatus.PENDING) {
                  throw new IllegalStateException("Only PENDING notifications can start sending");
                }

                Timestamp leaseUntil = document.getTimestamp("leaseUntil");

                if (leaseUntil == null || !toInstantRequired(leaseUntil).isAfter(Instant.now())) {

                  throw new IllegalStateException("Notification claim lease has expired");
                }

                String outcome = document.getString("deliveryOutcome");

                if (!NotificationDeliveryOutcome.NOT_ATTEMPTED.name().equals(outcome)) {

                  throw new IllegalStateException("Notification is not in NOT_ATTEMPTED state");
                }

                Map<String, Object> updates = new HashMap<>();

                updates.put("deliveryOutcome", NotificationDeliveryOutcome.SENDING.name());

                transaction.update(reference, updates);

                return null;
              })
          .get(properties.operationTimeout().toMillis(), TimeUnit.MILLISECONDS);

    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();

      throw new FirestorePersistenceException(
          "Interrupted while marking notification as SENDING", exception);

    } catch (TimeoutException exception) {
      throw new FirestorePersistenceException(
          "Timed out while marking notification as SENDING", exception);

    } catch (ExecutionException exception) {
      throw new FirestorePersistenceException("Failed to mark notification as SENDING", exception);

    } catch (RuntimeException exception) {
      throw new FirestorePersistenceException("Failed to mark notification as SENDING", exception);
    }
  }

  // ---------------------------------------------------------
  // MARK AS SENT
  // ---------------------------------------------------------

  @Override
  public void markAsSent(String documentId, String claimToken, Instant notifiedAt) {

    Objects.requireNonNull(notifiedAt, "Notification time must not be null");

    updateNotificationStatus(documentId, claimToken, NotificationStatus.SENT, notifiedAt);
  }

  // ---------------------------------------------------------
  // MARK AS FAILED - LEGACY
  // ---------------------------------------------------------

  @Override
  public void markAsFailed(String documentId, String claimToken) {

    updateNotificationStatus(documentId, claimToken, NotificationStatus.FAILED, null);
  }

  // ---------------------------------------------------------
  // MARK AS FAILED - DELIVERY OUTCOME
  // ---------------------------------------------------------

  @Override
  public void markAsFailed(
      String documentId,
      String claimToken,
      NotificationDeliveryOutcome outcome,
      Instant nextRetryAt) {

    Objects.requireNonNull(outcome, "Delivery outcome must not be null");

    if (outcome != NotificationDeliveryOutcome.CONFIRMED_NOT_SENT
        && outcome != NotificationDeliveryOutcome.UNKNOWN) {

      throw new IllegalArgumentException("Invalid delivery outcome for failed notification");
    }

    if (outcome == NotificationDeliveryOutcome.UNKNOWN && nextRetryAt != null) {

      throw new IllegalArgumentException(
          "Unknown delivery outcomes cannot be retried automatically");
    }

    if (outcome == NotificationDeliveryOutcome.CONFIRMED_NOT_SENT && nextRetryAt == null) {

      throw new IllegalArgumentException("Confirmed failures require a retry time");
    }

    updateNotificationFailure(documentId, claimToken, outcome, nextRetryAt);
  }

  // ---------------------------------------------------------
  // UPDATE NOTIFICATION STATUS
  // ---------------------------------------------------------

  private void updateNotificationStatus(
      String documentId, String claimToken, NotificationStatus targetStatus, Instant notifiedAt) {

    validateDocumentId(documentId);
    validateClaimToken(claimToken);

    DocumentReference reference = getReference(documentId);

    try {
      firestore
          .runTransaction(
              transaction -> {
                DocumentSnapshot document = transaction.get(reference).get();

                validateClaimOwnership(document, claimToken);

                NotificationStatus currentStatus = getStatus(document);

                if (currentStatus == targetStatus) {
                  return null;
                }

                if (currentStatus != NotificationStatus.PENDING) {
                  throw new IllegalStateException("Invalid notification status transition");
                }

                Map<String, Object> updates = new HashMap<>();

                updates.put("status", targetStatus.name());

                updates.put("leaseUntil", null);

                if (targetStatus == NotificationStatus.SENT) {

                  updates.put("notifiedAt", toTimestamp(notifiedAt));

                  updates.put("deliveryOutcome", NotificationDeliveryOutcome.CONFIRMED_SENT.name());

                  updates.put("nextRetryAt", null);

                } else {

                  // A generic failure cannot prove that
                  // the message was never delivered.
                  updates.put("deliveryOutcome", NotificationDeliveryOutcome.UNKNOWN.name());

                  updates.put("nextRetryAt", null);
                }

                transaction.update(reference, updates);

                return null;
              })
          .get(properties.operationTimeout().toMillis(), TimeUnit.MILLISECONDS);

    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();

      throw new FirestorePersistenceException(
          "Interrupted while updating notification status", exception);

    } catch (TimeoutException exception) {
      throw new FirestorePersistenceException(
          "Timed out while updating notification status", exception);

    } catch (ExecutionException exception) {
      throw new FirestorePersistenceException("Failed to update notification status", exception);

    } catch (RuntimeException exception) {
      throw new FirestorePersistenceException("Failed to update notification status", exception);
    }
  }

  // ---------------------------------------------------------
  // UPDATE NOTIFICATION FAILURE
  // ---------------------------------------------------------

  private void updateNotificationFailure(
      String documentId,
      String claimToken,
      NotificationDeliveryOutcome outcome,
      Instant nextRetryAt) {

    validateDocumentId(documentId);
    validateClaimToken(claimToken);

    DocumentReference reference = getReference(documentId);

    try {
      firestore
          .runTransaction(
              transaction -> {
                DocumentSnapshot document = transaction.get(reference).get();

                validateClaimOwnership(document, claimToken);

                NotificationStatus status = getStatus(document);

                if (status != NotificationStatus.PENDING) {
                  throw new IllegalStateException(
                      "Only PENDING notifications can be marked as FAILED");
                }

                Map<String, Object> updates = new HashMap<>();

                updates.put("status", NotificationStatus.FAILED.name());

                updates.put("leaseUntil", null);

                updates.put("deliveryOutcome", outcome.name());

                updates.put("nextRetryAt", nextRetryAt == null ? null : toTimestamp(nextRetryAt));

                transaction.update(reference, updates);

                return null;
              })
          .get(properties.operationTimeout().toMillis(), TimeUnit.MILLISECONDS);

    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();

      throw new FirestorePersistenceException(
          "Interrupted while marking notification as failed", exception);

    } catch (TimeoutException exception) {
      throw new FirestorePersistenceException(
          "Timed out while marking notification as failed", exception);

    } catch (ExecutionException exception) {
      throw new FirestorePersistenceException(
          "Failed to update notification delivery outcome", exception);

    } catch (RuntimeException exception) {
      throw new FirestorePersistenceException(
          "Failed to update notification delivery outcome", exception);
    }
  }

  // ---------------------------------------------------------
  // VALIDATION HELPERS
  // ---------------------------------------------------------

  private void validateInitialClaim(NotificationRecord record) {

    Objects.requireNonNull(record, "Notification record must not be null");

    validateDocumentId(record.documentId());

    if (record.status() != NotificationStatus.PENDING
        || record.source() == null
        || record.source().isBlank()
        || record.eventTime() == null
        || !Double.isFinite(record.magnitude())
        || record.createdAt() == null
        || record.expiresAt() == null
        || record.notifiedAt() != null
        || record.claimToken() == null
        || record.claimToken().isBlank()
        || record.attemptCount() != 1) {

      throw new IllegalArgumentException("Invalid initial claim record");
    }
  }

  private void validateDocumentId(String documentId) {

    if (documentId == null || documentId.isBlank()) {
      throw new IllegalArgumentException("Document ID must not be blank");
    }
  }

  private void validateClaimToken(String claimToken) {

    if (claimToken == null || claimToken.isBlank()) {
      throw new IllegalArgumentException("Claim token must not be blank");
    }
  }

  private void validateClaimOwnership(DocumentSnapshot document, String claimToken) {

    if (!document.exists()) {
      throw new IllegalStateException("Notification record does not exist");
    }

    if (!claimToken.equals(document.getString("claimToken"))) {
      throw new IllegalStateException("Notification claim token mismatch");
    }
  }

  private NotificationStatus getStatus(DocumentSnapshot document) {

    return NotificationStatus.valueOf(Objects.requireNonNull(document.getString("status")));
  }

  // ---------------------------------------------------------
  // FIRESTORE HELPERS
  // ---------------------------------------------------------

  private DocumentReference getReference(String documentId) {

    return firestore.collection(COLLECTION_NAME).document(documentId);
  }

  private Timestamp toTimestamp(Instant instant) {

    return Timestamp.ofTimeSecondsAndNanos(instant.getEpochSecond(), instant.getNano());
  }

  private Instant toInstantRequired(Timestamp timestamp) {

    Objects.requireNonNull(timestamp, "Required Firestore timestamp is missing");

    return timestamp.toDate().toInstant();
  }

  private Instant toInstantNullable(Timestamp timestamp) {

    return timestamp == null ? null : timestamp.toDate().toInstant();
  }

  private boolean isAlreadyExists(Throwable cause) {

    if (cause instanceof ApiException apiException) {
      return apiException.getStatusCode().getCode()
          == com.google.api.gax.rpc.StatusCode.Code.ALREADY_EXISTS;
    }

    if (cause instanceof StatusRuntimeException grpcException) {
      return grpcException.getStatus().getCode() == Status.Code.ALREADY_EXISTS;
    }

    return false;
  }

  private Map<String, Object> initialClaimData(
      NotificationRecord record, Instant createdAt, Instant leaseUntil) {

    Map<String, Object> data = new HashMap<>();

    data.put("source", record.source());
    data.put("sourceEventId", record.sourceEventId());
    data.put("eventTime", toTimestamp(record.eventTime()));
    data.put("magnitude", record.magnitude());
    data.put("status", NotificationStatus.PENDING.name());
    data.put("createdAt", toTimestamp(createdAt));
    data.put("notifiedAt", null);
    data.put("expiresAt", toTimestamp(record.expiresAt()));
    data.put("attemptCount", 1);
    data.put("leaseUntil", toTimestamp(leaseUntil));
    data.put("claimToken", record.claimToken());

    data.put("deliveryOutcome", NotificationDeliveryOutcome.NOT_ATTEMPTED.name());

    data.put("nextRetryAt", null);

    return data;
  }
}
