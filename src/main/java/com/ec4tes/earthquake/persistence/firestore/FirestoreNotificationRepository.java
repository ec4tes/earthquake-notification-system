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
    this.firestore = firestore;
    this.properties = properties;
  }

  @Override
  public Optional<NotificationRecord> findById(String documentId) {
    if (documentId == null || documentId.isBlank()) {
      throw new IllegalArgumentException("Document ID must not be blank");
    }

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
      if (exception instanceof FirestorePersistenceException) {
        throw exception;
      }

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
        Objects.requireNonNull(document.getTimestamp("eventTime")).toDate().toInstant(),
        magnitude,
        NotificationStatus.valueOf(status),
        Objects.requireNonNull(document.getTimestamp("createdAt")).toDate().toInstant(),
        document.getTimestamp("notifiedAt") == null
            ? null
            : document.getTimestamp("notifiedAt").toDate().toInstant(),
        Objects.requireNonNull(document.getTimestamp("expiresAt")).toDate().toInstant(),
        Math.toIntExact(attemptCount),
        document.getTimestamp("leaseUntil") == null
            ? null
            : document.getTimestamp("leaseUntil").toDate().toInstant(),
        document.getString("claimToken"),
        outcome,
        document.getTimestamp("nextRetryAt") == null
            ? null
            : document.getTimestamp("nextRetryAt").toDate().toInstant());
  }

  @Override
  public boolean tryClaim(NotificationRecord record) {
    Objects.requireNonNull(record, "Notification record must not be null");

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

  @Override
  public ClaimResult claim(NotificationRecord record, NotificationClaimPolicy policy, Instant now) {

    Objects.requireNonNull(record, "Notification record must not be null");

    Objects.requireNonNull(policy, "Claim policy must not be null");

    Objects.requireNonNull(now, "Current time must not be null");

    validateInitialClaim(record);

    if (!record.expiresAt().isAfter(now)) {
      throw new IllegalArgumentException("Claim must not be expired");
    }

    DocumentReference reference =
        firestore.collection(COLLECTION_NAME).document(record.documentId());

    try {
      return firestore
          .runTransaction(
              transaction -> {
                DocumentSnapshot snapshot = transaction.get(reference).get();

                if (snapshot.exists()) {
                  NotificationStatus status =
                      NotificationStatus.valueOf(
                          Objects.requireNonNull(snapshot.getString("status")));

                  if (status == NotificationStatus.SENT) {
                    return ClaimResult.rejected(ClaimStatus.ALREADY_SENT);
                  }

                  Long attempts = Objects.requireNonNull(snapshot.getLong("attemptCount"));

                  if (attempts >= policy.maxAttempts()) {
                    return ClaimResult.rejected(ClaimStatus.RETRY_LIMIT_REACHED);
                  }

                  if (status == NotificationStatus.PENDING) {
                    Timestamp leaseUntil = snapshot.getTimestamp("leaseUntil");

                    if (leaseUntil != null && leaseUntil.toDate().toInstant().isAfter(now)) {

                      return ClaimResult.rejected(ClaimStatus.ALREADY_CLAIMED);
                    }
                  }

                  if (status != NotificationStatus.FAILED) {
                    return ClaimResult.rejected(ClaimStatus.RETRY_NOT_ALLOWED);
                  }

                  String outcomeValue = snapshot.getString("deliveryOutcome");

                  if (!NotificationDeliveryOutcome.CONFIRMED_NOT_SENT.name().equals(outcomeValue)) {
                    return ClaimResult.rejected(ClaimStatus.RETRY_NOT_ALLOWED);
                  }

                  Timestamp nextRetryAt = snapshot.getTimestamp("nextRetryAt");

                  if (nextRetryAt == null || nextRetryAt.toDate().toInstant().isAfter(now)) {
                    return ClaimResult.rejected(ClaimStatus.RETRY_NOT_ALLOWED);
                  }

                  Map<String, Object> updates = new HashMap<>();

                  updates.put("status", NotificationStatus.PENDING.name());
                  updates.put("attemptCount", Math.addExact(attempts, 1L));
                  updates.put("claimToken", record.claimToken());
                  updates.put("leaseUntil", toTimestamp(now.plus(policy.leaseDuration())));
                  updates.put("deliveryOutcome", NotificationDeliveryOutcome.NOT_ATTEMPTED.name());
                  updates.put("nextRetryAt", null);

                  transaction.update(reference, updates);

                  return ClaimResult.acquired(record.claimToken());
                }

                transaction.create(
                    reference, initialClaimData(record, now, now.plus(policy.leaseDuration())));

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
      if (exception instanceof FirestorePersistenceException) {
        throw exception;
      }

      throw new FirestorePersistenceException("Failed to claim notification", exception);
    }
  }

  private void validateInitialClaim(NotificationRecord record) {
    if (record.documentId() == null || record.documentId().isBlank()) {

      throw new IllegalArgumentException("Document ID must not be blank");
    }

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

  @Override
  public void markAsSent(String documentId, String claimToken, Instant notifiedAt) {

    Objects.requireNonNull(notifiedAt, "Notification time must not be null");

    updateNotificationStatus(documentId, claimToken, NotificationStatus.SENT, notifiedAt);
  }

  @Override
  public void markAsFailed(String documentId, String claimToken) {

    updateNotificationStatus(documentId, claimToken, NotificationStatus.FAILED, null);
  }

  private void updateNotificationStatus(
      String documentId, String claimToken, NotificationStatus targetStatus, Instant notifiedAt) {

    if (documentId == null || documentId.isBlank()) {
      throw new IllegalArgumentException("Document ID must not be blank");
    }

    if (claimToken == null || claimToken.isBlank()) {
      throw new IllegalArgumentException("Claim token must not be blank");
    }

    DocumentReference reference = firestore.collection(COLLECTION_NAME).document(documentId);

    try {
      firestore
          .runTransaction(
              transaction -> {
                DocumentSnapshot document = transaction.get(reference).get();

                if (!document.exists()) {
                  throw new IllegalStateException("Notification record does not exist");
                }

                String storedClaimToken = document.getString("claimToken");

                if (!claimToken.equals(storedClaimToken)) {
                  throw new IllegalStateException("Notification claim token mismatch");
                }

                NotificationStatus currentStatus =
                    NotificationStatus.valueOf(
                        Objects.requireNonNull(document.getString("status")));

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
                  // The existing failure method cannot establish
                  // that Telegram definitely did not deliver.
                  // Keep automatic retries disabled.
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
      if (exception instanceof FirestorePersistenceException) {
        throw exception;
      }

      throw new FirestorePersistenceException("Failed to update notification status", exception);
    }
  }

  private Timestamp toTimestamp(Instant instant) {
    return Timestamp.ofTimeSecondsAndNanos(instant.getEpochSecond(), instant.getNano());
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

  private void updateNotificationFailure(
      String documentId,
      String claimToken,
      NotificationDeliveryOutcome outcome,
      Instant nextRetryAt) {

    if (documentId == null || documentId.isBlank()) {
      throw new IllegalArgumentException("Document ID must not be blank");
    }

    if (claimToken == null || claimToken.isBlank()) {
      throw new IllegalArgumentException("Claim token must not be blank");
    }

    DocumentReference reference = firestore.collection(COLLECTION_NAME).document(documentId);

    try {
      firestore
          .runTransaction(
              transaction -> {
                DocumentSnapshot document = transaction.get(reference).get();

                if (!document.exists()) {
                  throw new IllegalStateException("Notification record does not exist");
                }

                if (!claimToken.equals(document.getString("claimToken"))) {
                  throw new IllegalStateException("Notification claim token mismatch");
                }

                NotificationStatus status =
                    NotificationStatus.valueOf(
                        Objects.requireNonNull(document.getString("status")));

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
    }
  }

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
}
