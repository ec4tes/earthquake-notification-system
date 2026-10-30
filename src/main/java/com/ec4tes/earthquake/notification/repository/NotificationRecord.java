package com.ec4tes.earthquake.notification.repository;

import java.time.Instant;

public record NotificationRecord(
    String documentId,
    String source,
    String sourceEventId,
    Instant eventTime,
    double magnitude,
    NotificationStatus status,
    Instant createdAt,
    Instant notifiedAt,
    Instant expiresAt,
    int attemptCount,
    Instant leaseUntil,
    String claimToken,
    NotificationDeliveryOutcome deliveryOutcome,
    Instant nextRetryAt) {

  public NotificationRecord(
      String documentId,
      String source,
      String sourceEventId,
      Instant eventTime,
      double magnitude,
      NotificationStatus status,
      Instant createdAt,
      Instant notifiedAt,
      Instant expiresAt,
      int attemptCount,
      Instant leaseUntil,
      String claimToken) {

    this(
        documentId,
        source,
        sourceEventId,
        eventTime,
        magnitude,
        status,
        createdAt,
        notifiedAt,
        expiresAt,
        attemptCount,
        leaseUntil,
        claimToken,
        null,
        null);
  }
}
