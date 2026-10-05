package com.ec4tes.earthquake.notification.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;

import com.ec4tes.earthquake.config.EarthquakeFilterProperties;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.domain.EarthquakeSource;
import com.ec4tes.earthquake.earthquake.filter.EarthquakeFilterPipeline;
import com.ec4tes.earthquake.earthquake.service.HaversineDistanceCalculator;
import com.ec4tes.earthquake.notification.domain.NotificationDecisionResult;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class NotificationDecisionEngineTest {

  private NotificationDecisionEngine engine;

  @BeforeEach
  void setUp() {
    EarthquakeFilterProperties properties =
        new EarthquakeFilterProperties(39.0, 35.0, 4.0, 150.0, 30);

    EarthquakeFilterPipeline pipeline =
        new EarthquakeFilterPipeline(
            List.of(
                context -> context.earthquake().magnitude() >= properties.minMagnitude(),
                context -> context.distanceKm() <= properties.maxDistanceKm()));

    engine =
        new NotificationDecisionEngine(pipeline, new HaversineDistanceCalculator(), properties);
  }

  @ParameterizedTest
  @MethodSource("decisionScenarios")
  void shouldProduceExpectedAcceptedAndRejectedCounts(
      List<Earthquake> earthquakes, int expectedAccepted, int expectedRejected) {

    NotificationDecisionResult result = engine.evaluate(earthquakes);

    assertEquals(expectedAccepted, result.acceptedCount());
    assertEquals(expectedRejected, result.rejectedCount());
  }

  @Test
  void shouldReturnCandidatesInDeterministicOrder() {
    Earthquake olderHigherMagnitude =
        earthquake("event-1", "2026-10-05T10:00:00Z", 5.0, 39.0, 35.0);

    Earthquake newerLowerMagnitude = earthquake("event-2", "2026-10-05T11:00:00Z", 4.5, 39.0, 35.0);

    Earthquake newestHighestMagnitude =
        earthquake("event-3", "2026-10-05T11:00:00Z", 5.5, 39.0, 35.0);

    NotificationDecisionResult result =
        engine.evaluate(List.of(olderHigherMagnitude, newerLowerMagnitude, newestHighestMagnitude));

    List<String> orderedIds =
        result.candidates().stream()
            .map(candidate -> candidate.earthquake().sourceEventId())
            .toList();

    assertIterableEquals(List.of("event-3", "event-2", "event-1"), orderedIds);
  }

  @Test
  void shouldReturnSameResultForSameInput() {
    List<Earthquake> earthquakes =
        List.of(
            earthquake("event-1", "2026-10-05T11:00:00Z", 4.5, 39.0, 35.0),
            earthquake("event-2", "2026-10-05T10:00:00Z", 5.0, 39.0, 35.0));

    NotificationDecisionResult firstResult = engine.evaluate(earthquakes);
    NotificationDecisionResult secondResult = engine.evaluate(earthquakes);

    assertEquals(firstResult, secondResult);
  }

  private static Stream<Arguments> decisionScenarios() {
    return Stream.of(
        Arguments.of(List.of(), 0, 0),
        Arguments.of(
            List.of(earthquake("accepted-1", "2026-10-05T11:00:00Z", 4.5, 39.0, 35.0)), 1, 0),
        Arguments.of(
            List.of(earthquake("rejected-magnitude", "2026-10-05T11:00:00Z", 3.5, 39.0, 35.0)),
            0,
            1),
        Arguments.of(
            List.of(
                earthquake("accepted-1", "2026-10-05T11:00:00Z", 4.5, 39.0, 35.0),
                earthquake("rejected-magnitude", "2026-10-05T10:00:00Z", 3.0, 39.0, 35.0)),
            1,
            1));
  }

  private static Earthquake earthquake(
      String sourceEventId,
      String occurredAt,
      double magnitude,
      double latitude,
      double longitude) {

    return new Earthquake(
        sourceEventId,
        Instant.parse(occurredAt),
        latitude,
        longitude,
        10.0,
        magnitude,
        "ML",
        "Test Location",
        EarthquakeSource.AFAD);
  }

  @Test
  void shouldNotMutateInputList() {
    List<Earthquake> earthquakes =
        new java.util.ArrayList<>(
            List.of(
                earthquake("event-1", "2026-10-05T11:00:00Z", 4.5, 39.0, 35.0),
                earthquake("event-2", "2026-10-05T10:00:00Z", 5.0, 39.0, 35.0)));

    List<Earthquake> originalOrder = List.copyOf(earthquakes);

    engine.evaluate(earthquakes);

    assertIterableEquals(originalOrder, earthquakes);
  }
}
