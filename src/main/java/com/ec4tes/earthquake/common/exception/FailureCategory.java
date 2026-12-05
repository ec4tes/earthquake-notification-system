package com.ec4tes.earthquake.common.exception;

import com.ec4tes.earthquake.client.afad.exception.*;
import com.ec4tes.earthquake.client.telegram.exception.*;
import com.ec4tes.earthquake.persistence.exception.FirestorePersistenceException;

/** Bounded labels only: never expose exception messages, HTTP bodies or credentials. */
public enum FailureCategory {
  VALIDATION,
  CLIENT,
  TIMEOUT,
  RATE_LIMIT,
  PERSISTENCE,
  UNEXPECTED;

  public static FailureCategory classify(Throwable error) {
    if (error instanceof FirestorePersistenceException) return PERSISTENCE;
    if (error instanceof AfadTimeoutException || error instanceof TelegramTimeoutException)
      return TIMEOUT;
    if ((error instanceof AfadHttpException e && e.getStatusCode() == 429)
        || (error instanceof TelegramHttpException telegram && telegram.getStatusCode() == 429)
        || (error instanceof TelegramApiException api
            && Integer.valueOf(429).equals(api.getErrorCode()))) return RATE_LIMIT;
    if (error instanceof AfadClientException || error instanceof TelegramClientException)
      return CLIENT;
    return UNEXPECTED;
  }
}
