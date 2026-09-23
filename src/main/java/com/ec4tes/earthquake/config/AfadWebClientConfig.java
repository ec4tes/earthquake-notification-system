package com.ec4tes.earthquake.config;

import com.ec4tes.earthquake.client.afad.exception.AfadHttpException;
import io.netty.channel.ChannelOption;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;

@Configuration(proxyBeanMethods = false)
public class AfadWebClientConfig {

  @Bean("afadWebClient")
  public WebClient afadWebClient(
      WebClient.Builder builder, AfadProperties afadProperties, HttpProperties httpProperties) {

    HttpClient httpClient =
        HttpClient.create()
            .option(
                ChannelOption.CONNECT_TIMEOUT_MILLIS,
                Math.toIntExact(httpProperties.connectionTimeout().toMillis()))
            .responseTimeout(httpProperties.readTimeout());

    return builder
        .baseUrl(afadProperties.baseUrl().toString())
        .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
        .defaultHeader(HttpHeaders.USER_AGENT, "earthquake-notification-system/1.0")
        .defaultStatusHandler(
            HttpStatusCode::isError,
            response -> Mono.just(new AfadHttpException(response.statusCode().value())))
        .clientConnector(new ReactorClientHttpConnector(httpClient))
        .build();
  }
}
