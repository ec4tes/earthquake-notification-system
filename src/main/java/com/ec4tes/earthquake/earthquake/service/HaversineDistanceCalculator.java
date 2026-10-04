package com.ec4tes.earthquake.earthquake.service;

import org.springframework.stereotype.Component;

@Component
public class HaversineDistanceCalculator {

  private static final double EARTH_RADIUS_KM = 6371.0088;

  public double calculate(
      double latitude1, double longitude1, double latitude2, double longitude2) {

    validateCoordinates(latitude1, longitude1);
    validateCoordinates(latitude2, longitude2);

    double latitudeDifference = Math.toRadians(latitude2 - latitude1);
    double longitudeDifference = Math.toRadians(longitude2 - longitude1);

    double latitude1Radians = Math.toRadians(latitude1);
    double latitude2Radians = Math.toRadians(latitude2);

    double a =
        Math.pow(Math.sin(latitudeDifference / 2), 2)
            + Math.cos(latitude1Radians)
                * Math.cos(latitude2Radians)
                * Math.pow(Math.sin(longitudeDifference / 2), 2);

    double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));

    return EARTH_RADIUS_KM * c;
  }

  private void validateCoordinates(double latitude, double longitude) {
    if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0) {
      throw new IllegalArgumentException("Latitude must be a finite value between -90 and 90");
    }

    if (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
      throw new IllegalArgumentException("Longitude must be a finite value between -180 and 180");
    }
  }
}
