package com.ec4tes.earthquake.job.domain;

public record EarthquakeCheckResult(
    String jobId, int foundCount, int eligibleCount, int sentCount, int failedCount) {}
