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
    EarthquakeFilterContext context = contextWithMagnitude(4.1);

    assertTrue(filter.test(context));
  }

  @Test
  void shouldAcceptEarthquakeWhenMagnitudeEqualsMinimum() {
    EarthquakeFilterContext context = contextWithMagnitude(4.0);

    assertTrue(filter.test(context));
  }

  @Test
  void shouldRejectEarthquakeWhenMagnitudeIsBelowMinimum() {
    EarthquakeFilterContext context = contextWithMagnitude(3.9);

    assertFalse(filter.test(context));
  }

  private EarthquakeFilterContext contextWithMagnitude(double magnitude) {
    Earthquake earthquake =
        new Earthquake(
            "test-event-1",
            Instant.parse("2026-10-04T12:00:00Z"),
            39.0,
            35.0,
            10.0,
            magnitude,
            "ML",
            "Test Location",
            EarthquakeSource.AFAD);

    return new EarthquakeFilterContext(earthquake, 50.0);
  }
}
