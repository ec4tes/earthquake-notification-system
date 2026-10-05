package com.ec4tes.earthquake.earthquake.filter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ec4tes.earthquake.config.EarthquakeFilterProperties;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.domain.EarthquakeSource;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class MaximumEventAgeFilterTest {

  private static final Instant NOW = Instant.parse("2026-10-04T12:00:00Z");

  private final EarthquakeFilterProperties properties =
      new EarthquakeFilterProperties(39.0, 35.0, 0.0, 100.0, 30);

  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

  private final MaximumEventAgeFilter filter = new MaximumEventAgeFilter(properties, clock);

  @Test
  void shouldAcceptEarthquakeWhenEventIsYoungerThanMaximumAge() {
    EarthquakeFilterContext context = contextOccurredAt(NOW.minusSeconds(29 * 60));

    assertTrue(filter.test(context));
  }

  @Test
  void shouldAcceptEarthquakeWhenEventAgeEqualsMaximumAge() {
    EarthquakeFilterContext context = contextOccurredAt(NOW.minusSeconds(30 * 60));

    assertTrue(filter.test(context));
  }

  @Test
  void shouldRejectEarthquakeWhenEventIsOlderThanMaximumAge() {
    EarthquakeFilterContext context = contextOccurredAt(NOW.minusSeconds((30 * 60) + 1));

    assertFalse(filter.test(context));
  }

  @Test
  void shouldRejectEarthquakeWhenOccurredAtIsInFuture() {
    EarthquakeFilterContext context = contextOccurredAt(NOW.plusSeconds(60));

    assertFalse(filter.test(context));
  }

  private EarthquakeFilterContext contextOccurredAt(Instant occurredAt) {
    Earthquake earthquake =
        new Earthquake(
            "test-event-1",
            occurredAt,
            39.0,
            35.0,
            10.0,
            4.0,
            "ML",
            "Test Location",
            EarthquakeSource.AFAD);

    return new EarthquakeFilterContext(earthquake, 50.0);
  }
}
