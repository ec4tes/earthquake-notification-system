package com.ec4tes.earthquake.notification.service;

import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Objects;
import org.springframework.stereotype.Component;

@Component
public class EarthquakeDocumentIdGenerator {

  public String generate(Earthquake earthquake) {

    Objects.requireNonNull(earthquake, "Earthquake must not be null");

    String sourceEventId = earthquake.sourceEventId();

    if (sourceEventId != null && !sourceEventId.isBlank()) {
      String normalizedId = sourceEventId.trim();

      if (normalizedId.matches("[A-Za-z0-9_-]+")) {
        return "afad-" + normalizedId;
      }

      return "afad-id-" + sha256(normalizedId);
    }

    String fingerprint =
        String.join(
            "|",
            "AFAD",
            earthquake.occurredAt().truncatedTo(ChronoUnit.SECONDS).toString(),
            normalize(earthquake.latitude(), 4),
            normalize(earthquake.longitude(), 4),
            normalize(earthquake.magnitude(), 1),
            normalize(earthquake.depthKm(), 1));

    return "afad-fp-" + sha256(fingerprint);
  }

  private String normalize(double value, int scale) {
    if (!Double.isFinite(value)) {
      throw new IllegalArgumentException("Invalid earthquake value");
    }

    return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).toPlainString();
  }

  private String sha256(String input) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");

      byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));

      return HexFormat.of().formatHex(hash);

    } catch (NoSuchAlgorithmException exception) {
      throw new IllegalStateException("SHA-256 algorithm is unavailable", exception);
    }
  }
}
