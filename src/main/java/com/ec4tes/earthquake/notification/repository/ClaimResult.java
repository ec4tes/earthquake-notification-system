package com.ec4tes.earthquake.notification.repository;

import java.util.Objects;

public record ClaimResult(ClaimStatus status, String claimToken) {

  public ClaimResult {
    Objects.requireNonNull(status, "Claim status must not be null");

    if (status == ClaimStatus.ACQUIRED && (claimToken == null || claimToken.isBlank())) {
      throw new IllegalArgumentException("An acquired claim must have a claim token");
    }

    if (status != ClaimStatus.ACQUIRED && claimToken != null) {
      throw new IllegalArgumentException("Rejected claims must not expose a claim token");
    }
  }

  public boolean acquired() {
    return status == ClaimStatus.ACQUIRED;
  }

  public static ClaimResult acquired(String claimToken) {
    return new ClaimResult(ClaimStatus.ACQUIRED, claimToken);
  }

  public static ClaimResult rejected(ClaimStatus status) {
    if (status == ClaimStatus.ACQUIRED) {
      throw new IllegalArgumentException("Use acquired() for successful claims");
    }

    return new ClaimResult(status, null);
  }
}
