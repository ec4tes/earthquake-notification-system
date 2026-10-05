package com.ec4tes.earthquake.notification.service;

import com.ec4tes.earthquake.config.EarthquakeFilterProperties;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.filter.EarthquakeFilterContext;
import com.ec4tes.earthquake.earthquake.filter.EarthquakeFilterPipeline;
import com.ec4tes.earthquake.earthquake.service.HaversineDistanceCalculator;
import com.ec4tes.earthquake.notification.domain.NotificationCandidate;
import com.ec4tes.earthquake.notification.domain.NotificationDecisionResult;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class NotificationDecisionEngine {

  private static final Comparator<NotificationCandidate> CANDIDATE_COMPARATOR =
      Comparator.comparing((NotificationCandidate candidate) -> candidate.earthquake().occurredAt())
          .reversed()
          .thenComparing(
              Comparator.comparingDouble(
                      (NotificationCandidate candidate) -> candidate.earthquake().magnitude())
                  .reversed())
          .thenComparingDouble(NotificationCandidate::distanceKm)
          .thenComparing(candidate -> candidate.earthquake().sourceEventId());

  private final EarthquakeFilterPipeline filterPipeline;
  private final HaversineDistanceCalculator distanceCalculator;
  private final EarthquakeFilterProperties properties;

  public NotificationDecisionEngine(
      EarthquakeFilterPipeline filterPipeline,
      HaversineDistanceCalculator distanceCalculator,
      EarthquakeFilterProperties properties) {
    this.filterPipeline = filterPipeline;
    this.distanceCalculator = distanceCalculator;
    this.properties = properties;
  }

  public NotificationDecisionResult evaluate(List<Earthquake> earthquakes) {
    List<NotificationCandidate> candidates = new ArrayList<>();
    int rejectedCount = 0;

    for (Earthquake earthquake : earthquakes) {
      double distanceKm =
          distanceCalculator.calculate(
              properties.latitude(),
              properties.longitude(),
              earthquake.latitude(),
              earthquake.longitude());

      EarthquakeFilterContext context = new EarthquakeFilterContext(earthquake, distanceKm);

      if (filterPipeline.test(context)) {
        candidates.add(new NotificationCandidate(earthquake, distanceKm));
      } else {
        rejectedCount++;
      }
    }

    candidates.sort(CANDIDATE_COMPARATOR);

    return new NotificationDecisionResult(candidates, candidates.size(), rejectedCount);
  }
}
