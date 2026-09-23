package com.ec4tes.earthquake.config;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class HttpPropertiesTest {

  @Test
  void shouldAcceptValidTimeouts() {
    assertTrue(isValid(Duration.ofSeconds(3), Duration.ofSeconds(5)));
  }

  @Test
  void shouldRejectZeroAndNegativeConnectionTimeout() {
    assertFalse(isValid(Duration.ZERO, Duration.ofSeconds(5)));
    assertFalse(isValid(Duration.ofMillis(-1), Duration.ofSeconds(5)));
  }

  @Test
  void shouldRejectConnectionTimeoutExceedingIntegerLimit() {
    Duration excessiveTimeout = Duration.ofMillis((long) Integer.MAX_VALUE + 1);

    assertFalse(isValid(excessiveTimeout, Duration.ofSeconds(5)));
  }

  @Test
  void shouldRejectZeroAndNegativeReadTimeout() {
    assertFalse(isValid(Duration.ofSeconds(3), Duration.ZERO));
    assertFalse(isValid(Duration.ofSeconds(3), Duration.ofSeconds(-1)));
  }

  private boolean isValid(Duration connectionTimeout, Duration readTimeout) {
    HttpProperties properties = new HttpProperties(connectionTimeout, readTimeout);

    try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
      return factory.getValidator().validate(properties).isEmpty();
    }
  }
}
