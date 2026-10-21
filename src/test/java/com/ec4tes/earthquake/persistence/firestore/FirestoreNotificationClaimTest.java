package com.ec4tes.earthquake.persistence.firestore;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.*;

import com.ec4tes.earthquake.notification.repository.NotificationRecord;
import com.ec4tes.earthquake.notification.repository.NotificationStatus;
import com.ec4tes.earthquake.persistence.exception.FirestorePersistenceException;
import com.ec4tes.earthquake.persistence.firestore.config.FirestoreProperties;
import com.google.api.core.ApiFuture;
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
class FirestoreNotificationClaimTest {

  private static final String DOCUMENT_ID = "afad-123456";

  @Mock private Firestore firestore;
  @Mock private CollectionReference collection;
  @Mock private DocumentReference documentReference;
  @Mock private ApiFuture<WriteResult> future;

  private FirestoreNotificationRepository repository;

  @BeforeEach
  void setUp() {
    FirestoreProperties properties =
        new FirestoreProperties(true, "test-project", Duration.ofSeconds(5));

    repository = new FirestoreNotificationRepository(firestore, properties);
  }

  private NotificationRecord createValidRecord() {
    Instant createdAt = Instant.parse("2026-10-21T12:00:00Z");

    return new NotificationRecord(
        DOCUMENT_ID,
        "AFAD",
        "123456",
        Instant.parse("2026-10-21T11:59:00Z"),
        4.5,
        NotificationStatus.PENDING,
        createdAt,
        null,
        createdAt.plus(Duration.ofDays(30)),
        1,
        createdAt.plus(Duration.ofMinutes(2)),
        "claim-123");
  }

  private void mockDocumentCreation() {
    when(firestore.collection("notified_earthquakes")).thenReturn(collection);

    when(collection.document(DOCUMENT_ID)).thenReturn(documentReference);

    when(documentReference.create(anyMap())).thenReturn(future);
  }

  @Test
  void tryClaimShouldReturnTrueWhenDocumentIsCreated() throws Exception {

    mockDocumentCreation();

    when(future.get(5000L, TimeUnit.MILLISECONDS)).thenReturn(mock(WriteResult.class));

    boolean result = repository.tryClaim(createValidRecord());

    assertTrue(result);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);

    verify(documentReference).create(captor.capture());

    Map<String, Object> data = captor.getValue();

    assertAll(
        () -> assertEquals("AFAD", data.get("source")),
        () -> assertEquals("123456", data.get("sourceEventId")),
        () -> assertEquals(4.5, data.get("magnitude")),
        () -> assertEquals("PENDING", data.get("status")),
        () -> assertEquals(1, data.get("attemptCount")),
        () -> assertEquals("claim-123", data.get("claimToken")),
        () -> assertNull(data.get("notifiedAt")),
        () -> assertNotNull(data.get("expiresAt")),
        () -> assertNotNull(data.get("leaseUntil")));
  }

  @Test
  void tryClaimShouldReturnFalseWhenDocumentAlreadyExists() throws Exception {

    mockDocumentCreation();

    ExecutionException failure = new ExecutionException(Status.ALREADY_EXISTS.asRuntimeException());

    when(future.get(5000L, TimeUnit.MILLISECONDS)).thenThrow(failure);

    boolean result = repository.tryClaim(createValidRecord());

    assertFalse(result);

    verify(documentReference).create(anyMap());
  }

  @Test
  void tryClaimShouldThrowPersistenceExceptionOnTimeout() throws Exception {

    mockDocumentCreation();

    when(future.get(5000L, TimeUnit.MILLISECONDS)).thenThrow(new TimeoutException("Timeout"));

    FirestorePersistenceException exception =
        assertThrows(
            FirestorePersistenceException.class, () -> repository.tryClaim(createValidRecord()));

    assertInstanceOf(TimeoutException.class, exception.getCause());
  }

  @Test
  void tryClaimShouldThrowPersistenceExceptionOnFirestoreFailure() throws Exception {

    mockDocumentCreation();

    ExecutionException failure =
        new ExecutionException(new IllegalStateException("Firestore unavailable"));

    when(future.get(5000L, TimeUnit.MILLISECONDS)).thenThrow(failure);

    FirestorePersistenceException exception =
        assertThrows(
            FirestorePersistenceException.class, () -> repository.tryClaim(createValidRecord()));

    assertSame(failure, exception.getCause());
  }

  @Test
  void tryClaimShouldRejectInvalidRecord() {

    NotificationRecord invalidRecord =
        new NotificationRecord(
            DOCUMENT_ID,
            "AFAD",
            "123456",
            Instant.now(),
            4.5,
            NotificationStatus.SENT,
            Instant.now(),
            null,
            Instant.now().plus(Duration.ofDays(30)),
            1,
            Instant.now().plus(Duration.ofMinutes(2)),
            "claim-123");

    assertThrows(IllegalArgumentException.class, () -> repository.tryClaim(invalidRecord));

    verifyNoInteractions(firestore);
  }

  @Test
  void tryClaimShouldRestoreInterruptFlag() throws Exception {

    mockDocumentCreation();

    when(future.get(5000L, TimeUnit.MILLISECONDS))
        .thenThrow(new InterruptedException("Interrupted"));

    try {
      FirestorePersistenceException exception =
          assertThrows(
              FirestorePersistenceException.class, () -> repository.tryClaim(createValidRecord()));

      assertInstanceOf(InterruptedException.class, exception.getCause());

      assertTrue(Thread.currentThread().isInterrupted());

    } finally {
      Thread.interrupted();
    }
  }
}
