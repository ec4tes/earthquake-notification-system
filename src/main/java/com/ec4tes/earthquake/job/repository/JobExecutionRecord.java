package com.ec4tes.earthquake.job.repository;

import java.time.Instant;

public record JobExecutionRecord(
    String jobId,
    Instant startedAt,
    Instant finishedAt,
    JobExecutionTrigger trigger,
    JobExecutionStatus status,
    int fetchedCount,
    int candidateCount,
    int notifiedCount,
    int skippedCount,
    int errorCount,
    String errorCode,
    Instant expiresAt) {}
