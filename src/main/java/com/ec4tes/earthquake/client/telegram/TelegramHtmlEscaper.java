package com.ec4tes.earthquake.client.telegram;

import org.springframework.stereotype.Component;

@Component
public class TelegramHtmlEscaper {

  public String escape(String text) {

    if (text == null || text.isEmpty()) {
      return text;
    }

    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }
}
