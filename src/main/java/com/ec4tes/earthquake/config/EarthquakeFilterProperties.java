package com.ec4tes.earthquake.config;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.earthquake.filter")
public record EarthquakeFilterProperties(

        @DecimalMin(value = "-90.0")
        @DecimalMax(value = "90.0")
        double latitude,

        @DecimalMin(value = "-180.0")
        @DecimalMax(value = "180.0")
        double longitude,

        @PositiveOrZero
        double minMagnitude,

        @Positive
        double maxDistanceKm

) {
}