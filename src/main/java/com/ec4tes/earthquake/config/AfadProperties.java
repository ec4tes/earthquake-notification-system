package com.ec4tes.earthquake.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.afad")
public record AfadProperties(@NotNull URI baseUrl) {

  @AssertTrue(message = "AFAD base URL must be a valid absolute HTTP/HTTPS URL")
  public boolean isBaseUrlValid() {
    if (baseUrl == null || !baseUrl.isAbsolute()) {
      return false;
    }

    String scheme = baseUrl.getScheme();

    return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
  }
}
