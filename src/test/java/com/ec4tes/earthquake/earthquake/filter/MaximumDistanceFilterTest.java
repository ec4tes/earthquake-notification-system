package com.ec4tes.earthquake.earthquake.filter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ec4tes.earthquake.config.EarthquakeFilterProperties;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.domain.EarthquakeSource;
import com.ec4tes.earthquake.earthquake.service.HaversineDistanceCalculator;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class MaximumDistanceFilterTest {

  private final HaversineDistanceCalculator distanceCalculator = new HaversineDistanceCalculator();

  private final EarthquakeFilterProperties properties =
      new EarthquakeFilterProperties(39.0, 35.0, 0.0, 100.0, 30);

  private final MaximumDistanceFilter filter =
      new MaximumDistanceFilter(properties, distanceCalculator);

  @Test
  void shouldAcceptEarthquakeWhenInsideMaximumDistance() {
    Earthquake earthquake = earthquakeAt(39.5, 35.0);

    boolean result = filter.test(earthquake);

    assertTrue(result);
  }

  @Test
  void shouldAcceptEarthquakeWhenAtSameLocation() {
    Earthquake earthquake = earthquakeAt(39.0, 35.0);

    boolean result = filter.test(earthquake);

    assertTrue(result);
  }

  @Test
  void shouldRejectEarthquakeWhenOutsideMaximumDistance() {
    Earthquake earthquake = earthquakeAt(40.0, 35.0);

    boolean result = filter.test(earthquake);

    assertFalse(result);
  }

  private Earthquake earthquakeAt(double latitude, double longitude) {
    return new Earthquake(
        "test-event-1",
        Instant.parse("2026-10-04T12:00:00Z"),
        latitude,
        longitude,
        10.0,
        4.0,
        "ML",
        "Test Location",
        EarthquakeSource.AFAD);
  }

  @Test
  void shouldAcceptEarthquakeWhenDistanceIsJustBelowMaximum() {
    HaversineDistanceCalculator calculator =
        new HaversineDistanceCalculator() {
          @Override
          public double calculate(
              double latitude1, double longitude1, double latitude2, double longitude2) {
            return 99.9;
          }
        };

    MaximumDistanceFilter boundaryFilter = new MaximumDistanceFilter(properties, calculator);

    assertTrue(boundaryFilter.test(earthquakeAt(39.0, 35.0)));
  }

  @Test
  void shouldAcceptEarthquakeWhenDistanceEqualsMaximum() {
    HaversineDistanceCalculator calculator =
        new HaversineDistanceCalculator() {
          @Override
          public double calculate(
              double latitude1, double longitude1, double latitude2, double longitude2) {
            return 100.0;
          }
        };

    MaximumDistanceFilter boundaryFilter = new MaximumDistanceFilter(properties, calculator);

    assertTrue(boundaryFilter.test(earthquakeAt(39.0, 35.0)));
  }

  @Test
  void shouldRejectEarthquakeWhenDistanceIsJustAboveMaximum() {
    HaversineDistanceCalculator calculator =
        new HaversineDistanceCalculator() {
          @Override
          public double calculate(
              double latitude1, double longitude1, double latitude2, double longitude2) {
            return 100.1;
          }
        };

    MaximumDistanceFilter boundaryFilter = new MaximumDistanceFilter(properties, calculator);

    assertFalse(boundaryFilter.test(earthquakeAt(39.0, 35.0)));
  }
}
