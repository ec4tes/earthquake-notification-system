package com.ec4tes.earthquake.client.telegram.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record TelegramSendMessageResponse(
    boolean ok, @JsonProperty("error_code") Integer errorCode, String description) {}
