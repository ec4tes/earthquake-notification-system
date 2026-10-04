package com.ec4tes.earthquake.earthquake.filter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ec4tes.earthquake.config.EarthquakeFilterProperties;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.domain.EarthquakeSource;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class MinimumMagnitudeFilterTest {

  private final EarthquakeFilterProperties properties =
      new EarthquakeFilterProperties(39.0, 35.0, 4.0, 100.0, 30);

  private final MinimumMagnitudeFilter filter = new MinimumMagnitudeFilter(properties);

  @Test
  void shouldAcceptEarthquakeWhenMagnitudeIsAboveMinimum() {
    Earthquake earthquake = earthquakeWithMagnitude(4.1);

    boolean result = filter.test(earthquake);

    assertTrue(result);
  }

  @Test
  void shouldAcceptEarthquakeWhenMagnitudeEqualsMinimum() {
    Earthquake earthquake = earthquakeWithMagnitude(4.0);

    boolean result = filter.test(earthquake);

    assertTrue(result);
  }

  @Test
  void shouldRejectEarthquakeWhenMagnitudeIsBelowMinimum() {
    Earthquake earthquake = earthquakeWithMagnitude(3.9);

    boolean result = filter.test(earthquake);

    assertFalse(result);
  }

  private Earthquake earthquakeWithMagnitude(double magnitude) {
    return new Earthquake(
        "test-event-1",
        Instant.parse("2026-10-04T12:00:00Z"),
        39.0,
        35.0,
        10.0,
        magnitude,
        "ML",
        "Test Location",
        EarthquakeSource.AFAD);
  }
}
