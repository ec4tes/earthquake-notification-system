package com.ec4tes.earthquake.persistence.exception;

public class FirestorePersistenceException extends RuntimeException {

  public FirestorePersistenceException(String message, Throwable cause) {
    super(message, cause);
  }

  public FirestorePersistenceException(String message) {
    super(message);
  }
}
