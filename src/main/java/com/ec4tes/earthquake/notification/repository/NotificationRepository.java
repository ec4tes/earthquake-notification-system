package com.ec4tes.earthquake.notification.repository;

import java.time.Instant;
import java.util.Optional;

public interface NotificationRepository {

  Optional<NotificationRecord> findById(String documentId);

  boolean tryClaim(NotificationRecord record);

  void markAsSent(String documentId, String claimToken, Instant notifiedAt);

  void markAsFailed(String documentId, String claimToken);
}
