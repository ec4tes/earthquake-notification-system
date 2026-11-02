package com.ec4tes.earthquake.job.domain;

import com.ec4tes.earthquake.job.repository.JobExecutionStatus;

public record EarthquakeCheckResult(
    String jobId,
    JobExecutionStatus status,
    int foundCount,
    int eligibleCount,
    int sentCount,
    int skippedCount,
    int failedCount) {

  // Existing callers remain compatible.
  public EarthquakeCheckResult(
      String jobId, int foundCount, int eligibleCount, int sentCount, int failedCount) {

    this(
        jobId,
        failedCount > 0 ? JobExecutionStatus.PARTIAL : JobExecutionStatus.SUCCESS,
        foundCount,
        eligibleCount,
        sentCount,
        0,
        failedCount);
  }
}
