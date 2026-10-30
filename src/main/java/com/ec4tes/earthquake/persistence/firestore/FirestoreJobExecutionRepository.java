package com.ec4tes.earthquake.persistence.firestore;

import com.ec4tes.earthquake.job.repository.JobExecutionRecord;
import com.ec4tes.earthquake.job.repository.JobExecutionRepository;
import com.ec4tes.earthquake.persistence.exception.FirestorePersistenceException;
import com.ec4tes.earthquake.persistence.firestore.config.FirestoreProperties;
import com.google.api.core.ApiFuture;
import com.google.api.gax.rpc.ApiException;
import com.google.cloud.Timestamp;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.WriteResult;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(prefix = "app.firestore", name = "enabled", havingValue = "true")
public class FirestoreJobExecutionRepository implements JobExecutionRepository {

  private static final String COLLECTION_NAME = "job_executions";

  private final Firestore firestore;
  private final FirestoreProperties properties;

  public FirestoreJobExecutionRepository(Firestore firestore, FirestoreProperties properties) {
    this.firestore = firestore;
    this.properties = properties;
  }

  @Override
  public void save(JobExecutionRecord record) {

    validate(record);

    Map<String, Object> data = new HashMap<>();

    data.put("startedAt", toTimestamp(record.startedAt()));
    data.put("finishedAt", toTimestamp(record.finishedAt()));
    data.put("trigger", record.trigger().name());
    data.put("status", record.status().name());
    data.put("fetchedCount", record.fetchedCount());
    data.put("candidateCount", record.candidateCount());
    data.put("notifiedCount", record.notifiedCount());
    data.put("skippedCount", record.skippedCount());
    data.put("errorCount", record.errorCount());
    data.put("errorCode", record.errorCode());
    data.put("expiresAt", toTimestamp(record.expiresAt()));

    try {
      ApiFuture<WriteResult> future =
          firestore.collection(COLLECTION_NAME).document(record.jobId()).create(data);

      future.get(properties.operationTimeout().toMillis(), TimeUnit.MILLISECONDS);

    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();

      throw new FirestorePersistenceException("Interrupted while saving job execution", exception);

    } catch (TimeoutException exception) {
      throw new FirestorePersistenceException("Timed out while saving job execution", exception);

    } catch (ExecutionException exception) {
      if (isAlreadyExists(exception.getCause())) {
        return;
      }

      throw new FirestorePersistenceException("Failed to save job execution", exception);

    } catch (RuntimeException exception) {
      throw new FirestorePersistenceException("Failed to save job execution", exception);
    }
  }

  private void validate(JobExecutionRecord record) {

    Objects.requireNonNull(record, "Job execution record must not be null");

    if (record.jobId() == null
        || record.jobId().isBlank()
        || record.startedAt() == null
        || record.finishedAt() == null
        || record.trigger() == null
        || record.status() == null
        || record.expiresAt() == null) {
      throw new IllegalArgumentException("Invalid job execution record");
    }

    if (record.finishedAt().isBefore(record.startedAt())
        || !record.expiresAt().isAfter(record.finishedAt())) {
      throw new IllegalArgumentException("Invalid job execution timestamps");
    }

    if (record.fetchedCount() < 0
        || record.candidateCount() < 0
        || record.notifiedCount() < 0
        || record.skippedCount() < 0
        || record.errorCount() < 0) {
      throw new IllegalArgumentException("Job execution counters must not be negative");
    }
  }

  private Timestamp toTimestamp(Instant instant) {
    return Timestamp.ofTimeSecondsAndNanos(instant.getEpochSecond(), instant.getNano());
  }

  private boolean isAlreadyExists(Throwable cause) {

    if (cause instanceof ApiException apiException) {
      return apiException.getStatusCode().getCode()
          == com.google.api.gax.rpc.StatusCode.Code.ALREADY_EXISTS;
    }

    if (cause instanceof StatusRuntimeException grpcException) {
      return grpcException.getStatus().getCode() == Status.Code.ALREADY_EXISTS;
    }

    return false;
  }
}
