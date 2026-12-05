package com.ec4tes.earthquake.monitoring;

import static org.junit.jupiter.api.Assertions.*;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

class JobTelemetryTest {
  @Test
  void recordsBoundedOutcomeAndDurationWithoutJobIdLabels() {
    var registry = new SimpleMeterRegistry();
    try {
      new JobTelemetry(registry).record("PARTIAL", 2_000_000, 1, 1);
      assertEquals(1, registry.get("earthquake.jobs").tag("outcome", "PARTIAL").counter().count());
      assertEquals(1, registry.get("earthquake.job.duration").timer().count());
      assertEquals(
          1, registry.get("earthquake.notifications").tag("outcome", "failed").counter().count());
      assertTrue(registry.getMeters().stream().allMatch(m -> m.getId().getTag("jobId") == null));
    } finally {
      registry.close();
    }
  }

  @Test
  void masksSecretsUrlsAndAuthorization() {
    var redactor = new SecretRedactingJsonCustomizer("test-secret-value", "test-chat-value");
    String result =
        redactor.redact(
            "token=test-secret-value chat=test-chat-value https://api.telegram.org/botother-test-value/sendMessage Authorization: Bearer test-identity-token");
    assertFalse(result.contains("test-secret-value"));
    assertFalse(result.contains("test-chat-value"));
    assertFalse(result.contains("other-test-value"));
    assertFalse(result.contains("test-identity-token"));
    assertTrue(result.contains("[REDACTED]"));
  }
}
