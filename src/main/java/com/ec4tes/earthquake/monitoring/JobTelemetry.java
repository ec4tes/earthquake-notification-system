package com.ec4tes.earthquake.monitoring;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Local metrics; structured completion logs remain the durable operational record. */
@Component
public class JobTelemetry {
  private final MeterRegistry registry;

  public JobTelemetry(MeterRegistry registry) {
    this.registry = registry;
  }

  public void record(String outcome, long durationNanos, int sent, int failed) {
    registry.counter("earthquake.jobs", "outcome", outcome).increment();
    registry
        .timer("earthquake.job.duration", "outcome", outcome)
        .record(Duration.ofNanos(durationNanos));
    registry.counter("earthquake.notifications", "outcome", "sent").increment(sent);
    registry.counter("earthquake.notifications", "outcome", "failed").increment(failed);
  }
}
