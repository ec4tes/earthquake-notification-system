package com.ec4tes.earthquake.earthquake.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class HaversineDistanceCalculatorTest {

  private final HaversineDistanceCalculator calculator = new HaversineDistanceCalculator();

  @Test
  void shouldReturnZeroForSameCoordinates() {
    double latitude = 39.9334;
    double longitude = 32.8597;

    double distance = calculator.calculate(latitude, longitude, latitude, longitude);

    assertThat(distance).isCloseTo(0.0, within(0.001));
  }

  private static org.assertj.core.data.Offset<Double> within(double tolerance) {
    return org.assertj.core.data.Offset.offset(tolerance);
  }

  @Test
  void shouldCalculateDistanceBetweenIstanbulAndAnkara() {
    double istanbulLatitude = 41.0082;
    double istanbulLongitude = 28.9784;

    double ankaraLatitude = 39.9334;
    double ankaraLongitude = 32.8597;

    double distance =
        calculator.calculate(istanbulLatitude, istanbulLongitude, ankaraLatitude, ankaraLongitude);

    assertThat(distance).isCloseTo(352.0, within(5.0));
  }

  @Test
  void shouldAcceptBoundaryCoordinates() {
    double distance = calculator.calculate(90.0, 180.0, -90.0, -180.0);

    assertThat(distance).isFinite();
    assertThat(distance).isGreaterThan(0.0);
  }

  @Test
  void shouldRejectLatitudeGreaterThan90() {
    assertThatThrownBy(() -> calculator.calculate(90.1, 32.8597, 39.9334, 32.8597))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Latitude");
  }

  @Test
  void shouldRejectLatitudeLessThanMinus90() {
    assertThatThrownBy(() -> calculator.calculate(-90.1, 32.8597, 39.9334, 32.8597))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Latitude");
  }

  @Test
  void shouldRejectLongitudeGreaterThan180() {
    assertThatThrownBy(() -> calculator.calculate(39.9334, 180.1, 39.9334, 32.8597))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Longitude");
  }

  @Test
  void shouldRejectLongitudeLessThanMinus180() {
    assertThatThrownBy(() -> calculator.calculate(39.9334, -180.1, 39.9334, 32.8597))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Longitude");
  }

  @Test
  void shouldRejectNaNCoordinate() {
    assertThatThrownBy(() -> calculator.calculate(Double.NaN, 32.8597, 39.9334, 32.8597))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Latitude");
  }

  @Test
  void shouldRejectInfiniteCoordinate() {
    assertThatThrownBy(
            () -> calculator.calculate(39.9334, Double.POSITIVE_INFINITY, 39.9334, 32.8597))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Longitude");
  }
}
