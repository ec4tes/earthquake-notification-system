package com.ec4tes.earthquake.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.earthquake.filter")
public record EarthquakeFilterProperties(
    @DecimalMin(value = "-90.0") @DecimalMax(value = "90.0") double latitude,
    @DecimalMin(value = "-180.0") @DecimalMax(value = "180.0") double longitude,
    @PositiveOrZero double minMagnitude,
    @Positive double maxDistanceKm,
    @Positive long maxEventAgeMinutes,
    List<@Valid DistanceBand> distanceBands) {

  @ConstructorBinding
  public EarthquakeFilterProperties {
    distanceBands = distanceBands == null ? List.of() : List.copyOf(distanceBands);
  }

  public EarthquakeFilterProperties(
      double latitude,
      double longitude,
      double minMagnitude,
      double maxDistanceKm,
      long maxEventAgeMinutes) {
    this(latitude, longitude, minMagnitude, maxDistanceKm, maxEventAgeMinutes, List.of());
  }

  /** Optional larger coverage for earthquakes at or above a magnitude threshold. */
  public record DistanceBand(@PositiveOrZero double minMagnitude, @Positive double maxDistanceKm) {}
}
