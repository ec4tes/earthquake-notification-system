package com.ec4tes.earthquake.notification.formatter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ec4tes.earthquake.client.telegram.TelegramHtmlEscaper;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.domain.EarthquakeSource;
import com.ec4tes.earthquake.notification.domain.NotificationCandidate;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class EarthquakeMessageFormatterTest {

  private final EarthquakeMessageFormatter formatter =
      new EarthquakeMessageFormatter(new TelegramHtmlEscaper());

  @Test
  void shouldFormatEarthquakeMessageExactly() {

    Earthquake earthquake =
        new Earthquake(
            "test-1001",
            Instant.parse("2026-10-10T12:30:00Z"),
            38.3552,
            38.3095,
            7.54,
            4.24,
            "ML",
            "Malatya <Battalgazi> & çevresi",
            EarthquakeSource.AFAD);

    NotificationCandidate candidate = new NotificationCandidate(earthquake, 42.36);

    String result = formatter.format(candidate);

    String expected =
        """
        🌍 Deprem Bilgilendirmesi

        Büyüklük: 4.2
        Yer: Malatya &lt;Battalgazi&gt; &amp; çevresi
        Tarih/Saat: 10.10.2026 15:30 (Türkiye saati)
        Derinlik: 7.5 km
        Yaklaşık mesafe: 42.4 km
        Kaynak: AFAD
        Harita: https://www.google.com/maps?q=38.355200,38.309500
        """;

    assertEquals(expected, result);
  }

  @Test
  void shouldUseFallbackWhenPlaceIsMissing() {

    Earthquake earthquake =
        new Earthquake(
            "test-1002",
            Instant.parse("2026-10-10T12:30:00Z"),
            38.3552,
            38.3095,
            7.5,
            4.2,
            "ML",
            null,
            EarthquakeSource.AFAD);

    NotificationCandidate candidate = new NotificationCandidate(earthquake, 42.0);

    String result = formatter.format(candidate);

    assertTrue(result.contains("Yer: Konum bilgisi yok"));
  }

  @Test
  void shouldTruncateVeryLongPlace() {

    String longPlace = "A".repeat(300);

    Earthquake earthquake =
        new Earthquake(
            "test-1003",
            Instant.parse("2026-10-10T12:30:00Z"),
            38.3552,
            38.3095,
            7.5,
            4.2,
            "ML",
            longPlace,
            EarthquakeSource.AFAD);

    NotificationCandidate candidate = new NotificationCandidate(earthquake, 42.0);

    String result = formatter.format(candidate);

    assertTrue(result.contains("Yer: " + "A".repeat(197) + "..."));
  }
}
