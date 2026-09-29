package com.ec4tes.earthquake.client.afad.mapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ec4tes.earthquake.client.afad.dto.AfadEarthquakeResponse;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.domain.EarthquakeSource;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

class AfadEarthquakeMapperTest {

  private final AfadEarthquakeMapper mapper = new AfadEarthquakeMapper();

  @Test
  void shouldMapValidAfadResponseToEarthquake() {
    AfadEarthquakeResponse response =
        new AfadEarthquakeResponse(
            "fixture-1001",
            "Test Location",
            "38.3552",
            "38.3095",
            "7.5",
            "ML",
            "4.2",
            "Türkiye",
            "Test Province",
            "Test District",
            "Test Neighborhood",
            "2026-09-22T16:30:00",
            false,
            null);

    Earthquake earthquake = mapper.toDomain(response);

    assertThat(earthquake.sourceEventId()).isEqualTo("fixture-1001");
    assertThat(earthquake.occurredAt()).isEqualTo(Instant.parse("2026-09-22T16:30:00Z"));
    assertThat(earthquake.latitude()).isEqualTo(38.3552);
    assertThat(earthquake.longitude()).isEqualTo(38.3095);
    assertThat(earthquake.depthKm()).isEqualTo(7.5);
    assertThat(earthquake.magnitude()).isEqualTo(4.2);
    assertThat(earthquake.magnitudeType()).isEqualTo("ML");
    assertThat(earthquake.place()).isEqualTo("Test Location");
    assertThat(earthquake.source()).isEqualTo(EarthquakeSource.AFAD);
  }

  @Test
  void shouldRejectResponseWhenRequiredFieldIsMissing() {
    AfadEarthquakeResponse response =
        new AfadEarthquakeResponse(
            null,
            "Test Location",
            "38.3552",
            "38.3095",
            "7.5",
            "ML",
            "4.2",
            "Türkiye",
            null,
            null,
            null,
            "2026-09-22T16:30:00",
            false,
            null);

    assertThatThrownBy(() -> mapper.toDomain(response))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("eventID");
  }

  @Test
  void shouldRejectResponseWhenNumericValueIsInvalid() {
    AfadEarthquakeResponse response =
        new AfadEarthquakeResponse(
            "fixture-invalid",
            "Test Location",
            "not-a-number",
            "38.3095",
            "7.5",
            "ML",
            "4.2",
            "Türkiye",
            null,
            null,
            null,
            "2026-09-22T16:30:00",
            false,
            null);

    assertThatThrownBy(() -> mapper.toDomain(response))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("fixture-invalid");
  }

  @Test
  void shouldRejectResponseWhenDateIsInvalid() {
    AfadEarthquakeResponse response =
        new AfadEarthquakeResponse(
            "fixture-invalid-date",
            "Test Location",
            "38.3552",
            "38.3095",
            "7.5",
            "ML",
            "4.2",
            "Türkiye",
            null,
            null,
            null,
            "invalid-date",
            false,
            null);

    assertThatThrownBy(() -> mapper.toDomain(response))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("fixture-invalid-date");
  }

  @Test
  void shouldMapEarthquakeFromSuccessFixture() throws Exception {
    ObjectMapper objectMapper = new ObjectMapper();

    try (InputStream inputStream =
        getClass().getResourceAsStream("/fixtures/afad/success-response.json")) {

      assertThat(inputStream).isNotNull();

      List<AfadEarthquakeResponse> responses =
          objectMapper.readValue(inputStream, new TypeReference<List<AfadEarthquakeResponse>>() {});

      assertThat(responses).hasSize(1);

      Earthquake earthquake = mapper.toDomain(responses.getFirst());

      assertThat(earthquake.sourceEventId()).isEqualTo("fixture-1001");
      assertThat(earthquake.occurredAt()).isEqualTo(Instant.parse("2026-09-22T16:30:00Z"));
      assertThat(earthquake.latitude()).isEqualTo(38.3552);
      assertThat(earthquake.longitude()).isEqualTo(38.3095);
      assertThat(earthquake.depthKm()).isEqualTo(7.5);
      assertThat(earthquake.magnitude()).isEqualTo(4.2);
      assertThat(earthquake.magnitudeType()).isEqualTo("ML");
      assertThat(earthquake.place()).isEqualTo("Test Location");
      assertThat(earthquake.source()).isEqualTo(EarthquakeSource.AFAD);
    }
  }

  @Test
  void shouldSkipInvalidRecordAndMapValidRecords() {
    AfadEarthquakeResponse validResponse =
        new AfadEarthquakeResponse(
            "fixture-valid",
            "Test Location",
            "38.3552",
            "38.3095",
            "7.5",
            "ML",
            "4.2",
            "Türkiye",
            null,
            null,
            null,
            "2026-09-22T16:30:00",
            false,
            null);

    AfadEarthquakeResponse invalidResponse =
        new AfadEarthquakeResponse(
            "fixture-invalid",
            "Invalid Location",
            "not-a-number",
            "38.3095",
            "7.5",
            "ML",
            "4.2",
            "Türkiye",
            null,
            null,
            null,
            "2026-09-22T16:30:00",
            false,
            null);

    List<Earthquake> earthquakes = mapper.toDomainList(List.of(validResponse, invalidResponse));

    assertThat(earthquakes).hasSize(1);
    assertThat(earthquakes.getFirst().sourceEventId()).isEqualTo("fixture-valid");
  }
}
