package com.ec4tes.earthquake.client.afad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ec4tes.earthquake.client.afad.mapper.AfadEarthquakeMapper;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.util.MultiValueMap;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class AfadEarthquakeProviderTest {

  @Mock private AfadApiClient afadApiClient;

  private AfadEarthquakeProvider provider;

  @BeforeEach
  void setUp() {
    MockitoAnnotations.openMocks(this);

    provider =
        new AfadEarthquakeProvider(afadApiClient, new AfadEarthquakeMapper(), new ObjectMapper());
  }

  @Test
  void shouldSendStartAndEndTimeToAfadClient() {
    when(afadApiClient.fetchEvents(any())).thenReturn(Mono.just(emptyArray()));

    Instant start = Instant.parse("2026-09-29T10:00:00Z");
    Instant end = Instant.parse("2026-09-29T12:00:00Z");

    provider.findEarthquakes(start, end);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<MultiValueMap<String, String>> captor =
        ArgumentCaptor.forClass(MultiValueMap.class);

    verify(afadApiClient).fetchEvents(captor.capture());

    MultiValueMap<String, String> params = captor.getValue();

    assertThat(params.getFirst("start")).isEqualTo("2026-09-29T10:00:00");
    assertThat(params.getFirst("end")).isEqualTo("2026-09-29T12:00:00");
    assertThat(params.getFirst("orderby")).isEqualTo("timedesc");
  }

  @Test
  void shouldReturnEmptyListWhenAfadReturnsNoEarthquakes() {
    when(afadApiClient.fetchEvents(any())).thenReturn(Mono.just(emptyArray()));

    List<Earthquake> result =
        provider.findEarthquakes(
            Instant.parse("2026-09-29T10:00:00Z"), Instant.parse("2026-09-29T12:00:00Z"));

    assertThat(result).isEmpty();
  }

  @Test
  void shouldRejectInvalidTimeRange() {
    Instant start = Instant.parse("2026-09-29T12:00:00Z");
    Instant end = Instant.parse("2026-09-29T10:00:00Z");

    assertThatThrownBy(() -> provider.findEarthquakes(start, end))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Start time");
  }

  @Test
  void shouldRejectNullStartTime() {
    Instant end = Instant.parse("2026-09-29T12:00:00Z");

    assertThatThrownBy(() -> provider.findEarthquakes(null, end))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Start time");
  }

  @Test
  void shouldRejectNullEndTime() {
    Instant start = Instant.parse("2026-09-29T10:00:00Z");

    assertThatThrownBy(() -> provider.findEarthquakes(start, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("End time");
  }

  private JsonNode emptyArray() {
    return new ObjectMapper().createArrayNode();
  }

  @Test
  void shouldRemoveDuplicatesAndSortByOccurredAt() {
    ObjectMapper objectMapper = new ObjectMapper();

    String json =
        """
        [
            {
            "eventID": "event-2",
            "location": "Second Earthquake",
            "latitude": "38.2000",
            "longitude": "38.3000",
            "depth": "7.0",
            "type": "ML",
            "magnitude": "3.2",
            "date": "2026-09-29T11:00:00"
            },
            {
            "eventID": "event-1",
            "location": "First Earthquake",
            "latitude": "38.1000",
            "longitude": "38.2000",
            "depth": "5.0",
            "type": "ML",
            "magnitude": "2.8",
            "date": "2026-09-29T10:00:00"
            },
            {
            "eventID": "event-2",
            "location": "Duplicate Earthquake",
            "latitude": "38.2000",
            "longitude": "38.3000",
            "depth": "7.0",
            "type": "ML",
            "magnitude": "3.2",
            "date": "2026-09-29T11:00:00"
            }
        ]
        """;

    JsonNode response = objectMapper.readTree(json);

    when(afadApiClient.fetchEvents(any())).thenReturn(Mono.just(response));

    List<Earthquake> result =
        provider.findEarthquakes(
            Instant.parse("2026-09-29T09:00:00Z"), Instant.parse("2026-09-29T12:00:00Z"));

    assertThat(result).hasSize(2);

    assertThat(result).extracting(Earthquake::sourceEventId).containsExactly("event-1", "event-2");

    assertThat(result.get(0).occurredAt()).isBefore(result.get(1).occurredAt());
  }
}
