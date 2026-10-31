package com.ec4tes.earthquake.notification.repository;

public enum NotificationDeliveryOutcome {
  NOT_ATTEMPTED,
  SENDING,
  CONFIRMED_NOT_SENT,
  UNKNOWN,
  CONFIRMED_SENT
}
