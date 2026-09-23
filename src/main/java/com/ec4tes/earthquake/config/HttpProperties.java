package com.ec4tes.earthquake.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.http")
public record HttpProperties(@NotNull Duration connectionTimeout, @NotNull Duration readTimeout) {

  @AssertTrue(message = "HTTP connection timeout must be between 1 ms and 2147483647 ms")
  public boolean isConnectionTimeoutValid() {
    return connectionTimeout != null
        && connectionTimeout.compareTo(Duration.ofMillis(1)) >= 0
        && connectionTimeout.compareTo(Duration.ofMillis(Integer.MAX_VALUE)) <= 0;
  }

  @AssertTrue(message = "HTTP read timeout must be greater than zero")
  public boolean isReadTimeoutValid() {
    return readTimeout != null && readTimeout.compareTo(Duration.ZERO) > 0;
  }
}
