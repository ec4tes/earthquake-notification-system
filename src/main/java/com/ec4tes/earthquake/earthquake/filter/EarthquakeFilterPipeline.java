package com.ec4tes.earthquake.earthquake.filter;

import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class EarthquakeFilterPipeline {

  private final List<EarthquakeFilter> filters;

  public EarthquakeFilterPipeline(List<EarthquakeFilter> filters) {
    this.filters = List.copyOf(filters);
  }

  public boolean test(Earthquake earthquake) {
    return filters.stream().allMatch(filter -> filter.test(earthquake));
  }
}
