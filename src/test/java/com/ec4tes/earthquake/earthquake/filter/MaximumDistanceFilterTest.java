package com.ec4tes.earthquake.earthquake.filter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ec4tes.earthquake.config.EarthquakeFilterProperties;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.domain.EarthquakeSource;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class MaximumDistanceFilterTest {

  private final EarthquakeFilterProperties properties =
      new EarthquakeFilterProperties(39.0, 35.0, 0.0, 100.0, 30);

  private final MaximumDistanceFilter filter = new MaximumDistanceFilter(properties);

  @Test
  void shouldAcceptEarthquakeWhenInsideMaximumDistance() {
    EarthquakeFilterContext context = contextWithDistance(50.0);

    assertTrue(filter.test(context));
  }

  @Test
  void shouldAcceptEarthquakeWhenAtSameLocation() {
    EarthquakeFilterContext context = contextWithDistance(0.0);

    assertTrue(filter.test(context));
  }

  @Test
  void shouldRejectEarthquakeWhenOutsideMaximumDistance() {
    EarthquakeFilterContext context = contextWithDistance(150.0);

    assertFalse(filter.test(context));
  }

  @Test
  void shouldAcceptEarthquakeWhenDistanceIsJustBelowMaximum() {
    EarthquakeFilterContext context = contextWithDistance(99.9);

    assertTrue(filter.test(context));
  }

  @Test
  void shouldAcceptEarthquakeWhenDistanceEqualsMaximum() {
    EarthquakeFilterContext context = contextWithDistance(100.0);

    assertTrue(filter.test(context));
  }

  @Test
  void shouldRejectEarthquakeWhenDistanceIsJustAboveMaximum() {
    EarthquakeFilterContext context = contextWithDistance(100.1);

    assertFalse(filter.test(context));
  }

  private EarthquakeFilterContext contextWithDistance(double distanceKm) {
    Earthquake earthquake =
        new Earthquake(
            "test-event-1",
            Instant.parse("2026-10-04T12:00:00Z"),
            39.0,
            35.0,
            10.0,
            4.0,
            "ML",
            "Test Location",
            EarthquakeSource.AFAD);

    return new EarthquakeFilterContext(earthquake, distanceKm);
  }
}
