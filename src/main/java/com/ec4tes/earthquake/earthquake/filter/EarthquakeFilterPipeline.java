package com.ec4tes.earthquake.earthquake.filter;

import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class EarthquakeFilterPipeline {

  private final List<EarthquakeFilter> filters;

  public EarthquakeFilterPipeline(List<EarthquakeFilter> filters) {
    this.filters = List.copyOf(filters);
  }

  public boolean test(EarthquakeFilterContext context) {
    return filters.stream().allMatch(filter -> filter.test(context));
  }
}
