package com.ec4tes.earthquake.earthquake.domain;

import java.time.Instant;
import java.util.Objects;

public record Earthquake(
    String sourceEventId,
    Instant occurredAt,
    double latitude,
    double longitude,
    double depthKm,
    double magnitude,
    String magnitudeType,
    String place,
    EarthquakeSource source) {

  public Earthquake {
    if (sourceEventId != null && sourceEventId.isBlank()) {
      throw new IllegalArgumentException("Source event ID must not be blank");
    }

    Objects.requireNonNull(occurredAt, "Occurred at must not be null");
    Objects.requireNonNull(source, "Earthquake source must not be null");

    validateLatitude(latitude);
    validateLongitude(longitude);
    validateDepth(depthKm);
    validateMagnitude(magnitude);
  }

  private static void validateLatitude(double latitude) {
    if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0) {
      throw new IllegalArgumentException("Latitude must be a finite value between -90 and 90");
    }
  }

  private static void validateLongitude(double longitude) {
    if (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
      throw new IllegalArgumentException("Longitude must be a finite value between -180 and 180");
    }
  }

  private static void validateDepth(double depthKm) {
    if (!Double.isFinite(depthKm) || depthKm < 0.0) {
      throw new IllegalArgumentException("Depth must be a finite non-negative value");
    }
  }

  private static void validateMagnitude(double magnitude) {
    if (!Double.isFinite(magnitude)) {
      throw new IllegalArgumentException("Magnitude must be a finite value");
    }
  }
}
