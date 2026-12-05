package com.ec4tes.earthquake.earthquake.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ec4tes.earthquake.config.EarthquakeFilterProperties;
import com.ec4tes.earthquake.config.EarthquakeFilterProperties.DistanceBand;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.domain.EarthquakeSource;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MagnitudeDistancePolicyTest {
  private static final Instant NOW = Instant.parse("2026-12-03T12:00:00Z");

  private final EarthquakeFilterProperties properties =
      new EarthquakeFilterProperties(
          38.35,
          38.31,
          4.5,
          150,
          10,
          List.of(new DistanceBand(6.0, 300), new DistanceBand(7.0, 400)));

  private final EarthquakeFilterPipeline pipeline =
      new EarthquakeFilterPipeline(
          List.of(
              new MinimumMagnitudeFilter(properties),
              new MaximumDistanceFilter(properties),
              new MaximumEventAgeFilter(properties, Clock.fixed(NOW, ZoneOffset.UTC))));

  @ParameterizedTest
  @CsvSource({
    "4.49, 1, false",
    "4.5, 150, true",
    "4.5, 150.01, false",
    "5.99, 200, false",
    "6.0, 200, true",
    "6.0, 300, true",
    "6.0, 300.01, false",
    "6.99, 350, false",
    "7.0, 350, true",
    "7.0, 400, true",
    "7.0, 400.01, false",
    "7.7, 275, true",
    "7.7, 401, false",
    "7.7, 1000, false"
  })
  void shouldApplyApprovedMagnitudeAndDistanceBoundaries(
      double magnitude, double distanceKm, boolean expected) {
    assertEquals(expected, pipeline.test(context(magnitude, distanceKm, NOW.minusSeconds(30))));
  }

  @Test
  void shouldStillRejectStaleAndFutureLargeEarthquakes() {
    assertTrue(pipeline.test(context(7.7, 275, NOW.minusSeconds(600))));
    assertFalse(pipeline.test(context(7.7, 275, NOW.minusSeconds(601))));
    assertFalse(pipeline.test(context(7.7, 275, NOW.plusSeconds(1))));
  }

  @Test
  void shouldUseWidestMatchingBandRegardlessOfConfigurationOrder() {
    EarthquakeFilterProperties reversed =
        new EarthquakeFilterProperties(
            38.35,
            38.31,
            4.5,
            150,
            10,
            List.of(new DistanceBand(7, 400), new DistanceBand(6, 300)));
    assertTrue(new MaximumDistanceFilter(reversed).test(context(7.7, 350, NOW)));
  }

  @Test
  void shouldNotNarrowBaseRadiusWhenOptionalBandIsSmaller() {
    EarthquakeFilterProperties smaller =
        new EarthquakeFilterProperties(
            38.35, 38.31, 4.5, 150, 10, List.of(new DistanceBand(7, 100)));
    assertTrue(new MaximumDistanceFilter(smaller).test(context(7.7, 150, NOW)));
  }

  private EarthquakeFilterContext context(double magnitude, double distanceKm, Instant occurredAt) {
    return new EarthquakeFilterContext(
        new Earthquake(
            "test-event",
            occurredAt,
            38.35,
            38.31,
            10,
            magnitude,
            "MW",
            "Test location",
            EarthquakeSource.AFAD),
        distanceKm);
  }
}
