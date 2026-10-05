package com.ec4tes.earthquake.earthquake.filter;

import com.ec4tes.earthquake.config.EarthquakeFilterProperties;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class MinimumMagnitudeFilter implements EarthquakeFilter {

  private static final Logger log = LoggerFactory.getLogger(MinimumMagnitudeFilter.class);

  private final EarthquakeFilterProperties properties;

  public MinimumMagnitudeFilter(EarthquakeFilterProperties properties) {
    this.properties = properties;
  }

  @Override
  public boolean test(EarthquakeFilterContext context) {
    Earthquake earthquake = context.earthquake();

    boolean accepted = earthquake.magnitude() >= properties.minMagnitude();

    if (!accepted) {
      log.debug(
          "Earthquake rejected by minimum magnitude filter. sourceEventId={}, magnitude={}, minMagnitude={}",
          earthquake.sourceEventId(),
          earthquake.magnitude(),
          properties.minMagnitude());
    }

    return accepted;
  }
}
