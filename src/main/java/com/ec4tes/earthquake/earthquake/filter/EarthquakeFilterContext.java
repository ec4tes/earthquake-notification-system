package com.ec4tes.earthquake.earthquake.filter;

import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import java.util.Objects;

public record EarthquakeFilterContext(Earthquake earthquake, double distanceKm) {

  public EarthquakeFilterContext {
    Objects.requireNonNull(earthquake, "Earthquake must not be null");

    if (!Double.isFinite(distanceKm) || distanceKm < 0.0) {
      throw new IllegalArgumentException("Distance must be a finite non-negative value");
    }
  }
}
