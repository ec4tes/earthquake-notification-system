package com.ec4tes.earthquake.client.telegram.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record TelegramSendMessageRequest(
    @JsonProperty("chat_id") String chatId,
    String text,
    @JsonProperty("parse_mode") String parseMode) {}
