package com.ec4tes.earthquake.client.telegram.exception;

public class TelegramTimeoutException extends TelegramClientException {

  public TelegramTimeoutException(Throwable cause) {
    super("Telegram API request timed out", cause);
  }
}
