package com.ec4tes.earthquake.config;

import io.netty.channel.ChannelOption;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;

@Configuration(proxyBeanMethods = false)
public class TelegramWebClientConfig {

  private static final String TELEGRAM_API_BASE_URL = "https://api.telegram.org";

  @Bean("telegramWebClient")
  public WebClient telegramWebClient(WebClient.Builder builder, HttpProperties httpProperties) {

    return telegramWebClient(builder, httpProperties, TELEGRAM_API_BASE_URL);
  }

  public WebClient telegramWebClient(
      WebClient.Builder builder, HttpProperties httpProperties, String baseUrl) {

    HttpClient httpClient =
        HttpClient.create()
            .option(
                ChannelOption.CONNECT_TIMEOUT_MILLIS,
                Math.toIntExact(httpProperties.connectionTimeout().toMillis()))
            .responseTimeout(httpProperties.readTimeout());

    return builder
        .baseUrl(baseUrl)
        .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
        .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
        .defaultHeader(HttpHeaders.USER_AGENT, "earthquake-notification-system/1.0")
        .clientConnector(new ReactorClientHttpConnector(httpClient))
        .build();
  }
}
