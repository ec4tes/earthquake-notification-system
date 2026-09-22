package com.ec4tes.earthquake.earthquake.domain;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class EarthquakeTest {

  @Test
  void shouldCreateEarthquakeWhenValuesAreValid() {
    Instant occurredAt = Instant.parse("2026-09-22T16:30:00Z");

    Earthquake earthquake =
        new Earthquake(
            "afad-12345",
            occurredAt,
            38.3552,
            38.3095,
            7.5,
            4.2,
            "ML",
            "Malatya",
            EarthquakeSource.AFAD);

    assertEquals("afad-12345", earthquake.sourceEventId());
    assertEquals(occurredAt, earthquake.occurredAt());
    assertEquals(38.3552, earthquake.latitude());
    assertEquals(38.3095, earthquake.longitude());
    assertEquals(7.5, earthquake.depthKm());
    assertEquals(4.2, earthquake.magnitude());
    assertEquals("ML", earthquake.magnitudeType());
    assertEquals("Malatya", earthquake.place());
    assertEquals(EarthquakeSource.AFAD, earthquake.source());
  }

  @Test
  void shouldRejectEarthquakeWhenSourceEventIdIsNull() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Earthquake(
                null,
                Instant.parse("2026-09-22T16:30:00Z"),
                38.3552,
                38.3095,
                7.5,
                4.2,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));
  }

  @Test
  void shouldRejectEarthquakeWhenSourceEventIdIsBlank() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Earthquake(
                "   ",
                Instant.parse("2026-09-22T16:30:00Z"),
                38.3552,
                38.3095,
                7.5,
                4.2,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));
  }

  @Test
  void shouldRejectEarthquakeWhenOccurredAtIsNull() {
    assertThrows(
        NullPointerException.class,
        () ->
            new Earthquake(
                "afad-12345",
                null,
                38.3552,
                38.3095,
                7.5,
                4.2,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));
  }

  @Test
  void shouldAcceptLatitudeAtValidBoundaries() {
    assertDoesNotThrow(
        () ->
            new Earthquake(
                "afad-north-pole",
                Instant.parse("2026-09-22T16:30:00Z"),
                90.0,
                38.3095,
                7.5,
                4.2,
                "ML",
                "Test Location",
                EarthquakeSource.AFAD));

    assertDoesNotThrow(
        () ->
            new Earthquake(
                "afad-south-pole",
                Instant.parse("2026-09-22T16:30:00Z"),
                -90.0,
                38.3095,
                7.5,
                4.2,
                "ML",
                "Test Location",
                EarthquakeSource.AFAD));
  }

  @Test
  void shouldRejectLatitudeOutsideValidRange() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Earthquake(
                "afad-12345",
                Instant.parse("2026-09-22T16:30:00Z"),
                90.1,
                38.3095,
                7.5,
                4.2,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));

    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Earthquake(
                "afad-12346",
                Instant.parse("2026-09-22T16:30:00Z"),
                -90.1,
                38.3095,
                7.5,
                4.2,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));
  }

  @Test
  void shouldRejectNonFiniteLatitude() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Earthquake(
                "afad-12345",
                Instant.parse("2026-09-22T16:30:00Z"),
                Double.NaN,
                38.3095,
                7.5,
                4.2,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));

    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Earthquake(
                "afad-12346",
                Instant.parse("2026-09-22T16:30:00Z"),
                Double.POSITIVE_INFINITY,
                38.3095,
                7.5,
                4.2,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));
  }

  @Test
  void shouldAcceptLongitudeAtValidBoundaries() {
    assertDoesNotThrow(
        () ->
            new Earthquake(
                "afad-east-boundary",
                Instant.parse("2026-09-22T16:30:00Z"),
                38.3552,
                180.0,
                7.5,
                4.2,
                "ML",
                "Test Location",
                EarthquakeSource.AFAD));

    assertDoesNotThrow(
        () ->
            new Earthquake(
                "afad-west-boundary",
                Instant.parse("2026-09-22T16:30:00Z"),
                38.3552,
                -180.0,
                7.5,
                4.2,
                "ML",
                "Test Location",
                EarthquakeSource.AFAD));
  }

  @Test
  void shouldRejectLongitudeOutsideValidRange() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Earthquake(
                "afad-12345",
                Instant.parse("2026-09-22T16:30:00Z"),
                38.3552,
                180.1,
                7.5,
                4.2,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));

    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Earthquake(
                "afad-12346",
                Instant.parse("2026-09-22T16:30:00Z"),
                38.3552,
                -180.1,
                7.5,
                4.2,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));
  }

  @Test
  void shouldRejectNonFiniteLongitude() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Earthquake(
                "afad-12345",
                Instant.parse("2026-09-22T16:30:00Z"),
                38.3552,
                Double.NaN,
                7.5,
                4.2,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));

    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Earthquake(
                "afad-12346",
                Instant.parse("2026-09-22T16:30:00Z"),
                38.3552,
                Double.NEGATIVE_INFINITY,
                7.5,
                4.2,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));
  }

  @Test
  void shouldAcceptZeroDepth() {
    assertDoesNotThrow(
        () ->
            new Earthquake(
                "afad-zero-depth",
                Instant.parse("2026-09-22T16:30:00Z"),
                38.3552,
                38.3095,
                0.0,
                4.2,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));
  }

  @Test
  void shouldRejectNegativeDepth() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Earthquake(
                "afad-negative-depth",
                Instant.parse("2026-09-22T16:30:00Z"),
                38.3552,
                38.3095,
                -1.0,
                4.2,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));
  }

  @Test
  void shouldRejectNonFiniteDepth() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Earthquake(
                "afad-invalid-depth",
                Instant.parse("2026-09-22T16:30:00Z"),
                38.3552,
                38.3095,
                Double.NaN,
                4.2,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));

    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Earthquake(
                "afad-infinite-depth",
                Instant.parse("2026-09-22T16:30:00Z"),
                38.3552,
                38.3095,
                Double.POSITIVE_INFINITY,
                4.2,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));
  }

  @Test
  void shouldAcceptFiniteMagnitudeIncludingNegativeValues() {
    assertDoesNotThrow(
        () ->
            new Earthquake(
                "afad-negative-magnitude",
                Instant.parse("2026-09-22T16:30:00Z"),
                38.3552,
                38.3095,
                7.5,
                -0.5,
                "ML",
                "Test Location",
                EarthquakeSource.AFAD));
  }

  @Test
  void shouldRejectNonFiniteMagnitude() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Earthquake(
                "afad-nan-magnitude",
                Instant.parse("2026-09-22T16:30:00Z"),
                38.3552,
                38.3095,
                7.5,
                Double.NaN,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));

    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Earthquake(
                "afad-infinite-magnitude",
                Instant.parse("2026-09-22T16:30:00Z"),
                38.3552,
                38.3095,
                7.5,
                Double.POSITIVE_INFINITY,
                "ML",
                "Malatya",
                EarthquakeSource.AFAD));
  }

  @Test
  void shouldRejectEarthquakeWhenSourceIsNull() {
    assertThrows(
        NullPointerException.class,
        () ->
            new Earthquake(
                "afad-12345",
                Instant.parse("2026-09-22T16:30:00Z"),
                38.3552,
                38.3095,
                7.5,
                4.2,
                "ML",
                "Malatya",
                null));
  }

  @Test
  void shouldAllowNullOptionalFields() {
    Earthquake earthquake =
        new Earthquake(
            "afad-12345",
            Instant.parse("2026-09-22T16:30:00Z"),
            38.3552,
            38.3095,
            7.5,
            4.2,
            null,
            null,
            EarthquakeSource.AFAD);

    assertNull(earthquake.magnitudeType());
    assertNull(earthquake.place());
  }
}
