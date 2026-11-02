package com.ec4tes.earthquake.persistence.firestore;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.*;

import com.ec4tes.earthquake.job.repository.JobExecutionRecord;
import com.ec4tes.earthquake.job.repository.JobExecutionRepository;
import com.ec4tes.earthquake.job.repository.JobExecutionStatus;
import com.ec4tes.earthquake.job.repository.JobExecutionTrigger;
import com.ec4tes.earthquake.persistence.exception.FirestorePersistenceException;
import com.ec4tes.earthquake.persistence.firestore.config.FirestoreProperties;
import com.google.api.core.ApiFuture;
import com.google.cloud.Timestamp;
import com.google.cloud.firestore.CollectionReference;
import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.WriteResult;
import io.grpc.Status;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FirestoreJobExecutionRepositoryTest {

  private static final String JOB_ID = "job-123";

  private static final Instant STARTED_AT = Instant.parse("2026-10-21T12:00:00Z");

  private static final Instant FINISHED_AT = Instant.parse("2026-10-21T12:00:02Z");

  @Mock private Firestore firestore;
  @Mock private CollectionReference collection;
  @Mock private DocumentReference reference;
  @Mock private ApiFuture<WriteResult> future;

  private JobExecutionRepository repository;

  @BeforeEach
  void setUp() {
    FirestoreProperties properties =
        new FirestoreProperties(true, "test-project", Duration.ofSeconds(5));

    repository = new FirestoreJobExecutionRepository(firestore, properties);
  }

  private JobExecutionRecord validRecord() {
    return new JobExecutionRecord(
        JOB_ID,
        STARTED_AT,
        FINISHED_AT,
        JobExecutionTrigger.SCHEDULED,
        JobExecutionStatus.SUCCESS,
        20,
        3,
        1,
        2,
        0,
        null,
        FINISHED_AT.plus(Duration.ofDays(7)));
  }

  private void mockCreation() {
    when(firestore.collection("job_executions")).thenReturn(collection);

    when(collection.document(JOB_ID)).thenReturn(reference);

    when(reference.create(anyMap())).thenReturn(future);
  }

  @Test
  void saveShouldCreateJobExecution() throws Exception {
    mockCreation();

    when(future.get(5000L, TimeUnit.MILLISECONDS)).thenReturn(mock(WriteResult.class));

    repository.save(validRecord());

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);

    verify(reference).create(captor.capture());

    Map<String, Object> data = captor.getValue();

    assertAll(
        () -> assertEquals("SCHEDULED", data.get("trigger")),
        () -> assertEquals("SUCCESS", data.get("status")),
        () -> assertEquals(20, data.get("fetchedCount")),
        () -> assertEquals(3, data.get("candidateCount")),
        () -> assertEquals(1, data.get("notifiedCount")),
        () -> assertEquals(2, data.get("skippedCount")),
        () -> assertEquals(0, data.get("errorCount")),
        () -> assertNull(data.get("errorCode")),
        () ->
            assertEquals(
                Timestamp.ofTimeSecondsAndNanos(STARTED_AT.getEpochSecond(), STARTED_AT.getNano()),
                data.get("startedAt")),
        () -> assertNotNull(data.get("finishedAt")),
        () -> assertNotNull(data.get("expiresAt")));

    verify(future).get(5000L, TimeUnit.MILLISECONDS);
  }

  @Test
  void saveShouldIgnoreAlreadyExistingJob() throws Exception {
    mockCreation();

    when(future.get(5000L, TimeUnit.MILLISECONDS))
        .thenThrow(new ExecutionException(Status.ALREADY_EXISTS.asRuntimeException()));

    assertDoesNotThrow(() -> repository.save(validRecord()));

    verify(reference).create(anyMap());
  }

  @Test
  void saveShouldThrowOnTimeout() throws Exception {
    mockCreation();

    when(future.get(5000L, TimeUnit.MILLISECONDS)).thenThrow(new TimeoutException("Timeout"));

    FirestorePersistenceException exception =
        assertThrows(FirestorePersistenceException.class, () -> repository.save(validRecord()));

    assertInstanceOf(TimeoutException.class, exception.getCause());
  }

  @Test
  void saveShouldWrapFirestoreFailure() throws Exception {
    mockCreation();

    ExecutionException failure =
        new ExecutionException(new IllegalStateException("Firestore unavailable"));

    when(future.get(5000L, TimeUnit.MILLISECONDS)).thenThrow(failure);

    FirestorePersistenceException exception =
        assertThrows(FirestorePersistenceException.class, () -> repository.save(validRecord()));

    assertSame(failure, exception.getCause());
  }

  @Test
  void saveShouldRejectNullRecord() {
    assertThrows(NullPointerException.class, () -> repository.save(null));

    verifyNoInteractions(firestore);
  }

  @Test
  void saveShouldRejectBlankJobId() {
    JobExecutionRecord record =
        new JobExecutionRecord(
            " ",
            STARTED_AT,
            FINISHED_AT,
            JobExecutionTrigger.SCHEDULED,
            JobExecutionStatus.SUCCESS,
            20,
            3,
            1,
            2,
            0,
            null,
            FINISHED_AT.plus(Duration.ofDays(7)));

    assertThrows(IllegalArgumentException.class, () -> repository.save(record));

    verifyNoInteractions(firestore);
  }

  @Test
  void saveShouldRejectNegativeCounters() {
    JobExecutionRecord record =
        new JobExecutionRecord(
            JOB_ID,
            STARTED_AT,
            FINISHED_AT,
            JobExecutionTrigger.MANUAL,
            JobExecutionStatus.FAILED,
            -1,
            0,
            0,
            0,
            1,
            "AFAD_ERROR",
            FINISHED_AT.plus(Duration.ofDays(7)));

    assertThrows(IllegalArgumentException.class, () -> repository.save(record));

    verifyNoInteractions(firestore);
  }

  @Test
  void saveShouldRejectInvalidTimestamps() {
    JobExecutionRecord record =
        new JobExecutionRecord(
            JOB_ID,
            FINISHED_AT,
            STARTED_AT,
            JobExecutionTrigger.SCHEDULED,
            JobExecutionStatus.SUCCESS,
            20,
            3,
            1,
            2,
            0,
            null,
            FINISHED_AT.plus(Duration.ofDays(7)));

    assertThrows(IllegalArgumentException.class, () -> repository.save(record));

    verifyNoInteractions(firestore);
  }

  @Test
  void saveShouldRestoreInterruptFlag() throws Exception {
    mockCreation();

    when(future.get(5000L, TimeUnit.MILLISECONDS))
        .thenThrow(new InterruptedException("Interrupted"));

    try {
      FirestorePersistenceException exception =
          assertThrows(FirestorePersistenceException.class, () -> repository.save(validRecord()));

      assertInstanceOf(InterruptedException.class, exception.getCause());

      assertTrue(Thread.currentThread().isInterrupted());

    } finally {
      Thread.interrupted();
    }
  }

  @Test
  void saveShouldPersistPartialJobExecution() throws Exception {

    mockCreation();

    when(future.get(5000L, TimeUnit.MILLISECONDS)).thenReturn(mock(WriteResult.class));

    JobExecutionRecord record =
        new JobExecutionRecord(
            JOB_ID,
            STARTED_AT,
            FINISHED_AT,
            JobExecutionTrigger.MANUAL,
            JobExecutionStatus.PARTIAL,
            5,
            3,
            1,
            1,
            1,
            "TELEGRAM_SEND_FAILED",
            FINISHED_AT.plus(Duration.ofDays(7)));

    repository.save(record);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);

    verify(reference).create(captor.capture());

    Map<String, Object> data = captor.getValue();

    assertAll(
        () -> assertEquals("MANUAL", data.get("trigger")),
        () -> assertEquals("PARTIAL", data.get("status")),
        () -> assertEquals(5, data.get("fetchedCount")),
        () -> assertEquals(3, data.get("candidateCount")),
        () -> assertEquals(1, data.get("notifiedCount")),
        () -> assertEquals(1, data.get("skippedCount")),
        () -> assertEquals(1, data.get("errorCount")),
        () -> assertEquals("TELEGRAM_SEND_FAILED", data.get("errorCode")));

    verify(future).get(5000L, TimeUnit.MILLISECONDS);
  }
}
