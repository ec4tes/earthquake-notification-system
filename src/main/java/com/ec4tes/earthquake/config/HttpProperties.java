package com.ec4tes.earthquake.config;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties(prefix = "app.http")
public record HttpProperties(

        @NotNull
        Duration connectionTimeout,

        @NotNull
        Duration readTimeout

) {
}