package com.ec4tes.earthquake.notification.repository;

import java.time.Duration;

public record NotificationClaimPolicy(
    Duration leaseDuration, Duration retryDelay, int maxAttempts) {

  public NotificationClaimPolicy {
    if (leaseDuration == null || leaseDuration.isZero() || leaseDuration.isNegative()) {
      throw new IllegalArgumentException("Lease duration must be positive");
    }

    if (retryDelay == null || retryDelay.isNegative()) {
      throw new IllegalArgumentException("Retry delay must not be negative");
    }

    if (maxAttempts < 1) {
      throw new IllegalArgumentException("Maximum attempts must be at least one");
    }
  }
}
