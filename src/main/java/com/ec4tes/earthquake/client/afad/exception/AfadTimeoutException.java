package com.ec4tes.earthquake.client.afad.exception;

public class AfadTimeoutException extends AfadClientException {

  public AfadTimeoutException(Throwable cause) {
    super("AFAD API request timed out", cause);
  }
}
