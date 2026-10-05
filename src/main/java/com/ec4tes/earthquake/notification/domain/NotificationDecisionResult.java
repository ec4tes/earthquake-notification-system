package com.ec4tes.earthquake.notification.domain;

import java.util.List;

public record NotificationDecisionResult(
    List<NotificationCandidate> candidates, int acceptedCount, int rejectedCount) {

  public NotificationDecisionResult {
    candidates = List.copyOf(candidates);
  }
}
