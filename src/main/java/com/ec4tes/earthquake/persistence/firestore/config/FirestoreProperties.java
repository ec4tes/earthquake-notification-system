package com.ec4tes.earthquake.persistence.firestore.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.firestore")
public record FirestoreProperties(
    boolean enabled, String projectId, @NotNull Duration operationTimeout) {

  @AssertTrue(message = "Firestore project-id must be configured when enabled")
  public boolean isProjectIdValid() {
    return !enabled || (projectId != null && !projectId.isBlank());
  }

  @AssertTrue(message = "Firestore operation-timeout must be positive")
  public boolean isOperationTimeoutValid() {
    return operationTimeout != null && !operationTimeout.isZero() && !operationTimeout.isNegative();
  }
}
