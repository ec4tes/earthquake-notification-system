package com.ec4tes.earthquake.client.telegram.exception;

public class TelegramHttpException extends TelegramClientException {

  private final int statusCode;

  public TelegramHttpException(int statusCode) {
    super("Telegram API request failed with HTTP status: " + statusCode);
    this.statusCode = statusCode;
  }

  public int getStatusCode() {
    return statusCode;
  }
}
