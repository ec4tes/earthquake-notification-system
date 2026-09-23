package com.ec4tes.earthquake.client.afad;

import com.ec4tes.earthquake.client.afad.exception.AfadClientException;
import com.ec4tes.earthquake.client.afad.exception.AfadConnectionException;
import com.ec4tes.earthquake.client.afad.exception.AfadParseException;
import com.ec4tes.earthquake.client.afad.exception.AfadTimeoutException;
import com.ec4tes.earthquake.config.HttpProperties;
import io.netty.channel.ConnectTimeoutException;
import io.netty.handler.timeout.ReadTimeoutException;
import java.net.SocketTimeoutException;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.codec.DecodingException;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

@Component
public class AfadApiClient {

  private static final String EVENTS_PATH = "/apiv2/event/filter";

  private final WebClient webClient;
  private final HttpProperties httpProperties;

  public AfadApiClient(
      @Qualifier("afadWebClient") WebClient webClient, HttpProperties httpProperties) {
    this.webClient = webClient;
    this.httpProperties = httpProperties;
  }

  public Mono<JsonNode> fetchEvents(MultiValueMap<String, String> queryParams) {

    return webClient
        .get()
        .uri(uriBuilder -> uriBuilder.path(EVENTS_PATH).queryParams(queryParams).build())
        .retrieve()
        .bodyToMono(JsonNode.class)
        .switchIfEmpty(
            Mono.error(
                new AfadParseException(
                    new IllegalStateException("AFAD returned an empty response"))))
        .timeout(httpProperties.connectionTimeout().plus(httpProperties.readTimeout()))
        .onErrorMap(DecodingException.class, AfadParseException::new)
        .onErrorMap(TimeoutException.class, AfadTimeoutException::new)
        .onErrorMap(WebClientRequestException.class, this::mapRequestException);
  }

  private AfadClientException mapRequestException(WebClientRequestException exception) {

    if (isTimeout(exception)) {
      return new AfadTimeoutException(exception);
    }

    return new AfadConnectionException(exception);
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
