package com.ec4tes.earthquake.notification.repository;

public enum ClaimStatus {
  ACQUIRED,
  ALREADY_SENT,
  ALREADY_CLAIMED,
  RETRY_NOT_ALLOWED,
  RETRY_LIMIT_REACHED
}
