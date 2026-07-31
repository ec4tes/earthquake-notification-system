package com.ecates.earthquakenotification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import jakarta.validation.constraints.NotBlank;

@ConfigurationProperties(prefix = "telegram")
public record TelegramProperties() {

    @NotBlank
    private String botToken;
    @NotBlank
    private String chatId;

}
