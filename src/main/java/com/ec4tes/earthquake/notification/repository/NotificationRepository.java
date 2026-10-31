package com.ec4tes.earthquake.notification.repository;

import java.time.Instant;
import java.util.Optional;

public interface NotificationRepository {

  Optional<NotificationRecord> findById(String documentId);

  boolean tryClaim(NotificationRecord record);

  default ClaimResult claim(
      NotificationRecord record, NotificationClaimPolicy policy, Instant now) {
    throw new UnsupportedOperationException("Atomic claim and recovery not implemented yet");
  }

  void markAsSent(String documentId, String claimToken, Instant notifiedAt);

  void markAsFailed(String documentId, String claimToken);

  void markAsFailed(
      String documentId,
      String claimToken,
      NotificationDeliveryOutcome outcome,
      Instant nextRetryAt);

  void markAsSending(String documentId, String claimToken);
}
