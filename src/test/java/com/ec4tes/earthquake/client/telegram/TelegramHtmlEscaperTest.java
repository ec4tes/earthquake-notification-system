package com.ec4tes.earthquake.client.telegram;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class TelegramHtmlEscaperTest {

  private final TelegramHtmlEscaper escaper = new TelegramHtmlEscaper();

  @Test
  void shouldEscapeHtmlSpecialCharacters() {

    String result = escaper.escape("Deprem <Malatya> & çevresi");

    assertEquals("Deprem &lt;Malatya&gt; &amp; çevresi", result);
  }

  @Test
  void shouldReturnEmptyStringWhenTextIsEmpty() {

    assertEquals("", escaper.escape(""));
  }

  @Test
  void shouldReturnNullWhenTextIsNull() {

    assertNull(escaper.escape(null));
  }
}
