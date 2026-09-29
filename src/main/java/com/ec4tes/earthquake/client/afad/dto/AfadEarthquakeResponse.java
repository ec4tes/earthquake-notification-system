package com.ec4tes.earthquake.client.afad.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AfadEarthquakeResponse(
    @JsonProperty("eventID") String eventId,
    String location,
    String latitude,
    String longitude,
    String depth,
    String type,
    String magnitude,
    String country,
    String province,
    String district,
    String neighborhood,
    String date,
    Boolean isEventUpdate,
    String lastUpdateDate) {}
