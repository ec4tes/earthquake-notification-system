package com.ec4tes.earthquake.client.afad.exception;

public class AfadClientException extends RuntimeException {

  public AfadClientException(String message) {
    super(message);
  }

  public AfadClientException(String message, Throwable cause) {
    super(message, cause);
  }
}
