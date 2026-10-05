package com.ec4tes.earthquake.earthquake.filter;

import com.ec4tes.earthquake.config.EarthquakeFilterProperties;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class MaximumEventAgeFilter implements EarthquakeFilter {

  private static final Logger log = LoggerFactory.getLogger(MaximumEventAgeFilter.class);

  private final EarthquakeFilterProperties properties;
  private final Clock clock;

  public MaximumEventAgeFilter(EarthquakeFilterProperties properties, Clock clock) {
    this.properties = properties;
    this.clock = clock;
  }

  @Override
  public boolean test(EarthquakeFilterContext context) {
    Earthquake earthquake = context.earthquake();

    Instant now = Instant.now(clock);
    Duration eventAge = Duration.between(earthquake.occurredAt(), now);
    Duration maximumAge = Duration.ofMinutes(properties.maxEventAgeMinutes());

    boolean accepted = !eventAge.isNegative() && eventAge.compareTo(maximumAge) <= 0;

    if (!accepted) {
      log.debug(
          "Earthquake rejected by maximum event age filter. sourceEventId={}, occurredAt={}, eventAgeMinutes={}, maxEventAgeMinutes={}",
          earthquake.sourceEventId(),
          earthquake.occurredAt(),
          eventAge.toMinutes(),
          properties.maxEventAgeMinutes());
    }

    return accepted;
  }
}
