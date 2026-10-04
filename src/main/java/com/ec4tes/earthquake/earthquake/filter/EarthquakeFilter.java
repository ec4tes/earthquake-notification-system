package com.ec4tes.earthquake.earthquake.filter;

import com.ec4tes.earthquake.earthquake.domain.Earthquake;

public interface EarthquakeFilter {

  boolean test(Earthquake earthquake);
}
