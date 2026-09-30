package com.ec4tes.earthquake.earthquake.service;

import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import java.time.Instant;
import java.util.List;

public interface EarthquakeProvider {

  List<Earthquake> findEarthquakes(Instant startTime, Instant endTime);
}
