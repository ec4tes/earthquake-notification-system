package com.ec4tes.earthquake.client.telegram.exception;

public class TelegramApiException extends TelegramClientException {

  private final Integer errorCode;

  public TelegramApiException(Integer errorCode) {
    super("Telegram API returned an unsuccessful response");
    this.errorCode = errorCode;
  }

  public Integer getErrorCode() {
    return errorCode;
  }
}
