package com.ec4tes.earthquake.client.afad.exception;

public class AfadHttpException extends AfadClientException {

  private final int statusCode;

  public AfadHttpException(int statusCode) {
    super("AFAD API returned HTTP status: " + statusCode);
    this.statusCode = statusCode;
  }

  public int getStatusCode() {
    return statusCode;
  }
}
