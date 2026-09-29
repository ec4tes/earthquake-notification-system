package com.ec4tes.earthquake.client.afad.mapper;

import com.ec4tes.earthquake.client.afad.dto.AfadEarthquakeResponse;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.domain.EarthquakeSource;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class AfadEarthquakeMapper {

  private static final Logger log = LoggerFactory.getLogger(AfadEarthquakeMapper.class);

  public Earthquake toDomain(AfadEarthquakeResponse response) {
    if (response == null) {
      throw new IllegalArgumentException("AFAD earthquake response must not be null");
    }

    String eventId = requireText(response.eventId(), "eventID");
    String date = requireText(response.date(), "date");
    String latitude = requireText(response.latitude(), "latitude");
    String longitude = requireText(response.longitude(), "longitude");
    String depth = requireText(response.depth(), "depth");
    String magnitude = requireText(response.magnitude(), "magnitude");

    try {
      return new Earthquake(
          eventId,
          LocalDateTime.parse(date).toInstant(ZoneOffset.UTC),
          Double.parseDouble(latitude),
          Double.parseDouble(longitude),
          Double.parseDouble(depth),
          Double.parseDouble(magnitude),
          response.type(),
          response.location(),
          EarthquakeSource.AFAD);
    } catch (RuntimeException exception) {
      throw new IllegalArgumentException(
          "Invalid AFAD earthquake record: eventID=" + eventId, exception);
    }
  }

  public List<Earthquake> toDomainList(List<AfadEarthquakeResponse> responses) {
    if (responses == null || responses.isEmpty()) {
      return List.of();
    }

    List<Earthquake> earthquakes = new ArrayList<>();

    for (AfadEarthquakeResponse response : responses) {
      try {
        earthquakes.add(toDomain(response));
      } catch (IllegalArgumentException exception) {
        log.warn("Skipping invalid AFAD earthquake record");
      }
    }

    return List.copyOf(earthquakes);
  }

  private String requireText(String value, String fieldName) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("Required AFAD field must not be blank: " + fieldName);
    }

    return value;
  }
}
