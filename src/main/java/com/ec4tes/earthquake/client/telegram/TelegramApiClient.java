package com.ec4tes.earthquake.client.telegram;

import com.ec4tes.earthquake.client.telegram.dto.TelegramSendMessageRequest;
import com.ec4tes.earthquake.client.telegram.dto.TelegramSendMessageResponse;
import com.ec4tes.earthquake.client.telegram.exception.TelegramApiException;
import com.ec4tes.earthquake.client.telegram.exception.TelegramHttpException;
import com.ec4tes.earthquake.client.telegram.exception.TelegramTimeoutException;
import com.ec4tes.earthquake.config.TelegramProperties;
import io.netty.channel.ConnectTimeoutException;
import io.netty.handler.timeout.ReadTimeoutException;
import java.net.SocketTimeoutException;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Mono;

@Component
public class TelegramApiClient {

  private static final String SEND_MESSAGE_PATH_TEMPLATE = "/bot{token}/sendMessage";
  private static final String PARSE_MODE = "HTML";

  private final WebClient webClient;
  private final TelegramProperties telegramProperties;
  private final TelegramHtmlEscaper telegramHtmlEscaper;

  public TelegramApiClient(
      @Qualifier("telegramWebClient") WebClient webClient,
      TelegramProperties telegramProperties,
      TelegramHtmlEscaper telegramHtmlEscaper) {
    this.webClient = webClient;
    this.telegramProperties = telegramProperties;
    this.telegramHtmlEscaper = telegramHtmlEscaper;
  }

  public Mono<Void> sendMessage(String text) {

    String escapedText = telegramHtmlEscaper.escape(text);

    TelegramSendMessageRequest request =
        new TelegramSendMessageRequest(telegramProperties.chatId(), escapedText, PARSE_MODE);
    return webClient
        .post()
        .uri(
            uriBuilder ->
                uriBuilder.path(SEND_MESSAGE_PATH_TEMPLATE).build(telegramProperties.botToken()))
        .bodyValue(request)
        .retrieve()
        .onStatus(
            HttpStatusCode::isError,
            response -> Mono.error(new TelegramHttpException(response.statusCode().value())))
        .bodyToMono(TelegramSendMessageResponse.class)
        .switchIfEmpty(Mono.error(new TelegramApiException(null)))
        .flatMap(
            response -> {
              if (!response.ok()) {
                return Mono.<Void>error(new TelegramApiException(response.errorCode()));
              }

              return Mono.<Void>empty();
            })
        .onErrorMap(
            WebClientRequestException.class,
            exception -> {
              if (isTimeout(exception)) {
                return new TelegramTimeoutException(exception);
              }

              return exception;
            });
  }

  private boolean isTimeout(Throwable exception) {

    Throwable cause = exception;

    while (cause != null) {

      if (cause instanceof TimeoutException
          || cause instanceof SocketTimeoutException
          || cause instanceof ConnectTimeoutException
          || cause instanceof ReadTimeoutException) {
        return true;
      }

      cause = cause.getCause();
    }

    return false;
  }
}
