package com.ec4tes.earthquake.client.afad;

import com.ec4tes.earthquake.client.afad.dto.AfadEarthquakeResponse;
import com.ec4tes.earthquake.client.afad.exception.AfadParseException;
import com.ec4tes.earthquake.client.afad.mapper.AfadEarthquakeMapper;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.service.EarthquakeProvider;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Component
public class AfadEarthquakeProvider implements EarthquakeProvider {

  private static final DateTimeFormatter AFAD_DATE_FORMATTER =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").withZone(ZoneOffset.UTC);

  private final AfadApiClient afadApiClient;
  private final AfadEarthquakeMapper mapper;
  private final ObjectMapper objectMapper;

  public AfadEarthquakeProvider(
      AfadApiClient afadApiClient, AfadEarthquakeMapper mapper, ObjectMapper objectMapper) {
    this.afadApiClient = afadApiClient;
    this.mapper = mapper;
    this.objectMapper = objectMapper;
  }

  @Override
  public List<Earthquake> findEarthquakes(Instant startTime, Instant endTime) {
    validateTimeRange(startTime, endTime);

    MultiValueMap<String, String> queryParams = createQueryParams(startTime, endTime);

    return afadApiClient
        .fetchEvents(queryParams)
        .map(
            jsonNode -> {
              if (!jsonNode.isArray()) {
                throw new AfadParseException(
                    new IllegalArgumentException("AFAD must return an array"));
              }
              List<AfadEarthquakeResponse> responses =
                  objectMapper.convertValue(
                      jsonNode, new TypeReference<List<AfadEarthquakeResponse>>() {});

              List<Earthquake> earthquakes = mapper.toDomainList(responses);

              return removeDuplicatesAndSort(earthquakes);
            })
        .block();
  }

  private MultiValueMap<String, String> createQueryParams(Instant startTime, Instant endTime) {

    MultiValueMap<String, String> queryParams = new LinkedMultiValueMap<>();

    queryParams.add("start", AFAD_DATE_FORMATTER.format(startTime));
    queryParams.add("end", AFAD_DATE_FORMATTER.format(endTime));
    queryParams.add("orderby", "timedesc");

    return queryParams;
  }

  private List<Earthquake> removeDuplicatesAndSort(List<Earthquake> earthquakes) {
    Map<String, Earthquake> uniqueEarthquakes = new LinkedHashMap<>();

    for (Earthquake earthquake : earthquakes) {
      uniqueEarthquakes.putIfAbsent(earthquake.sourceEventId(), earthquake);
    }

    return uniqueEarthquakes.values().stream()
        .sorted(Comparator.comparing(Earthquake::occurredAt))
        .toList();
  }

  private void validateTimeRange(Instant startTime, Instant endTime) {
    if (startTime == null) {
      throw new IllegalArgumentException("Start time must not be null");
    }

    if (endTime == null) {
      throw new IllegalArgumentException("End time must not be null");
    }

    if (startTime.isAfter(endTime)) {
      throw new IllegalArgumentException("Start time must not be after end time");
    }
  }
}
