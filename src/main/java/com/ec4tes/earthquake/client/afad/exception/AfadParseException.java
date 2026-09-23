package com.ec4tes.earthquake.client.afad.exception;

public class AfadParseException extends AfadClientException {

  public AfadParseException(Throwable cause) {
    super("Failed to parse AFAD API response", cause);
  }
}
