package com.ec4tes.earthquake.client.afad.exception;

public class AfadConnectionException extends AfadClientException {

  public AfadConnectionException(Throwable cause) {
    super("Could not connect to AFAD API", cause);
  }
}
