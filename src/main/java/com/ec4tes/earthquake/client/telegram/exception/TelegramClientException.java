package com.ec4tes.earthquake.client.telegram.exception;

public class TelegramClientException extends RuntimeException {

  public TelegramClientException(String message) {
    super(message);
  }

  public TelegramClientException(String message, Throwable cause) {
    super(message, cause);
  }
}
