package com.ec4tes.earthquake.notification.formatter;

import com.ec4tes.earthquake.client.telegram.TelegramHtmlEscaper;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.notification.domain.NotificationCandidate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;
import org.springframework.stereotype.Component;

@Component
public class EarthquakeMessageFormatter {

  private static final ZoneId TURKEY_ZONE = ZoneId.of("Europe/Istanbul");

  private static final DateTimeFormatter DATE_TIME_FORMATTER =
      DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(TURKEY_ZONE);

  private static final int MAX_PLACE_LENGTH = 200;

  private final TelegramHtmlEscaper htmlEscaper;

  public EarthquakeMessageFormatter(TelegramHtmlEscaper htmlEscaper) {
    this.htmlEscaper = htmlEscaper;
  }

  public String format(NotificationCandidate candidate) {

    Objects.requireNonNull(candidate, "Notification candidate must not be null");
    Objects.requireNonNull(candidate.earthquake(), "Earthquake must not be null");

    Earthquake earthquake = candidate.earthquake();

    String place = formatPlace(earthquake.place());
    String mapUrl = buildMapUrl(earthquake);

    return String.format(
        Locale.ROOT,
        """
        🌍 Deprem Bilgilendirmesi

        Büyüklük: %.1f
        Yer: %s
        Tarih/Saat: %s (Türkiye saati)
        Derinlik: %.1f km
        Yaklaşık mesafe: %.1f km
        Kaynak: AFAD
        Harita: %s
        """,
        earthquake.magnitude(),
        place,
        DATE_TIME_FORMATTER.format(earthquake.occurredAt()),
        earthquake.depthKm(),
        candidate.distanceKm(),
        mapUrl);
  }

  private String formatPlace(String place) {

    if (place == null || place.isBlank()) {
      return "Konum bilgisi yok";
    }

    String escapedPlace = htmlEscaper.escape(place);

    if (escapedPlace.length() <= MAX_PLACE_LENGTH) {
      return escapedPlace;
    }

    return escapedPlace.substring(0, MAX_PLACE_LENGTH - 3) + "...";
  }

  private String buildMapUrl(Earthquake earthquake) {

    return "https://www.google.com/maps?q="
        + String.format(Locale.ROOT, "%.6f,%.6f", earthquake.latitude(), earthquake.longitude());
  }
}
