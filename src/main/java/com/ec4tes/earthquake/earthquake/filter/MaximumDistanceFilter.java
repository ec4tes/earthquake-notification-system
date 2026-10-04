package com.ec4tes.earthquake.earthquake.filter;

import com.ec4tes.earthquake.config.EarthquakeFilterProperties;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.service.HaversineDistanceCalculator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class MaximumDistanceFilter implements EarthquakeFilter {

  private static final Logger log = LoggerFactory.getLogger(MaximumDistanceFilter.class);

  private final EarthquakeFilterProperties properties;
  private final HaversineDistanceCalculator distanceCalculator;

  public MaximumDistanceFilter(
      EarthquakeFilterProperties properties, HaversineDistanceCalculator distanceCalculator) {
    this.properties = properties;
    this.distanceCalculator = distanceCalculator;
  }

  @Override
  public boolean test(Earthquake earthquake) {
    double distanceKm =
        distanceCalculator.calculate(
            properties.latitude(),
            properties.longitude(),
            earthquake.latitude(),
            earthquake.longitude());

    boolean accepted = distanceKm <= properties.maxDistanceKm();

    if (!accepted) {
      log.debug(
          "Earthquake rejected by maximum distance filter. sourceEventId={}, distanceKm={}, maxDistanceKm={}",
          earthquake.sourceEventId(),
          distanceKm,
          properties.maxDistanceKm());
    }

    return accepted;
  }
}
