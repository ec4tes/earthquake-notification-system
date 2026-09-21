package com.ec4tes.earthquake.config;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.http")
public record HttpProperties(@NotNull Duration connectionTimeout, @NotNull Duration readTimeout) {}
