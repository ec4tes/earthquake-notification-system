package com.ec4tes.earthquake.notification.service;

import static org.junit.jupiter.api.Assertions.*;

import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.domain.EarthquakeSource;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EarthquakeDocumentIdGeneratorTest {

  private EarthquakeDocumentIdGenerator generator;

  @BeforeEach
  void setUp() {
    generator = new EarthquakeDocumentIdGenerator();
  }

  private Earthquake earthquake(String sourceEventId) {
    return new Earthquake(
        sourceEventId,
        Instant.parse("2026-10-30T12:00:00Z"),
        38.3552,
        38.3095,
        7.5,
        4.2,
        "ML",
        "Malatya",
        EarthquakeSource.AFAD);
  }

  @Test
  void shouldGenerateIdFromAfadEventId() {
    assertEquals("afad-123456", generator.generate(earthquake("123456")));
  }

  @Test
  void shouldGenerateSameIdForSameEvent() {
    String first = generator.generate(earthquake("123456"));
    String second = generator.generate(earthquake("123456"));

    assertEquals(first, second);
  }

  @Test
  void shouldTrimSourceEventId() {
    assertEquals("afad-123456", generator.generate(earthquake(" 123456 ")));
  }

  @Test
  void shouldGenerateFingerprintWhenEventIdIsMissing() {
    String documentId = generator.generate(earthquake(null));

    assertTrue(documentId.matches("afad-fp-[a-f0-9]{64}"));
  }

  @Test
  void shouldGenerateDeterministicFingerprint() {
    String first = generator.generate(earthquake(null));
    String second = generator.generate(earthquake(null));

    assertEquals(first, second);
  }

  @Test
  void shouldGenerateDifferentFingerprintForDifferentEvents() {
    Earthquake first = earthquake(null);

    Earthquake second =
        new Earthquake(
            null,
            Instant.parse("2026-10-30T12:01:00Z"),
            38.3552,
            38.3095,
            7.5,
            4.2,
            "ML",
            "Malatya",
            EarthquakeSource.AFAD);

    assertNotEquals(generator.generate(first), generator.generate(second));
  }

  @Test
  void shouldHashUnsafeSourceEventId() {
    String documentId = generator.generate(earthquake("AFAD/123"));

    assertTrue(documentId.matches("afad-id-[a-f0-9]{64}"));
  }

  @Test
  void shouldRejectNullEarthquake() {
    assertThrows(NullPointerException.class, () -> generator.generate(null));
  }
}
