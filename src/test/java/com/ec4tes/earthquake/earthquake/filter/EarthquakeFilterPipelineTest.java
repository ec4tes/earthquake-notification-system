package com.ec4tes.earthquake.earthquake.filter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.domain.EarthquakeSource;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class EarthquakeFilterPipelineTest {

  private final EarthquakeFilterContext context =
      new EarthquakeFilterContext(
          new Earthquake(
              "test-event-1",
              Instant.parse("2026-10-04T12:00:00Z"),
              39.0,
              35.0,
              10.0,
              4.0,
              "ML",
              "Test Location",
              EarthquakeSource.AFAD),
          50.0);

  @Test
  void shouldAcceptWhenAllFiltersAccept() {
    EarthquakeFilter acceptFilter1 = context -> true;
    EarthquakeFilter acceptFilter2 = context -> true;
    EarthquakeFilter acceptFilter3 = context -> true;

    EarthquakeFilterPipeline pipeline =
        new EarthquakeFilterPipeline(List.of(acceptFilter1, acceptFilter2, acceptFilter3));

    assertTrue(pipeline.test(context));
  }

  @Test
  void shouldRejectWhenAnyFilterRejects() {
    EarthquakeFilter acceptFilter = context -> true;
    EarthquakeFilter rejectFilter = context -> false;

    EarthquakeFilterPipeline pipeline =
        new EarthquakeFilterPipeline(List.of(acceptFilter, rejectFilter));

    assertFalse(pipeline.test(context));
  }

  @Test
  void shouldProduceSameResultRegardlessOfFilterOrder() {
    EarthquakeFilter acceptFilter1 = context -> true;
    EarthquakeFilter rejectFilter = context -> false;
    EarthquakeFilter acceptFilter2 = context -> true;

    EarthquakeFilterPipeline firstOrder =
        new EarthquakeFilterPipeline(List.of(acceptFilter1, rejectFilter, acceptFilter2));

    EarthquakeFilterPipeline secondOrder =
        new EarthquakeFilterPipeline(List.of(rejectFilter, acceptFilter2, acceptFilter1));

    EarthquakeFilterPipeline thirdOrder =
        new EarthquakeFilterPipeline(List.of(acceptFilter2, acceptFilter1, rejectFilter));

    assertFalse(firstOrder.test(context));
    assertFalse(secondOrder.test(context));
    assertFalse(thirdOrder.test(context));
  }
}
