package com.ec4tes.earthquake.earthquake.filter;

import com.ec4tes.earthquake.config.EarthquakeFilterProperties;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class MaximumDistanceFilter implements EarthquakeFilter {

  private static final Logger log = LoggerFactory.getLogger(MaximumDistanceFilter.class);

  private final EarthquakeFilterProperties properties;

  public MaximumDistanceFilter(EarthquakeFilterProperties properties) {
    this.properties = properties;
  }

  @Override
  public boolean test(EarthquakeFilterContext context) {
    Earthquake earthquake = context.earthquake();
    double distanceKm = context.distanceKm();

    double maximumDistanceKm = properties.maxDistanceKm();
    for (EarthquakeFilterProperties.DistanceBand band : properties.distanceBands()) {
      if (earthquake.magnitude() >= band.minMagnitude()) {
        maximumDistanceKm = Math.max(maximumDistanceKm, band.maxDistanceKm());
      }
    }

    boolean accepted = distanceKm <= maximumDistanceKm;

    if (!accepted) {
      log.debug(
          "Earthquake rejected by maximum distance filter. sourceEventId={}, distanceKm={}, maxDistanceKm={}",
          earthquake.sourceEventId(),
          distanceKm,
          maximumDistanceKm);
    }

    return accepted;
  }
}
