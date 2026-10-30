package com.ec4tes.earthquake.persistence.firestore;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.ec4tes.earthquake.notification.repository.NotificationDeliveryOutcome;
import com.ec4tes.earthquake.notification.repository.NotificationRecord;
import com.ec4tes.earthquake.notification.repository.NotificationStatus;
import com.ec4tes.earthquake.persistence.exception.FirestorePersistenceException;
import com.ec4tes.earthquake.persistence.firestore.config.FirestoreProperties;
import com.google.api.core.ApiFuture;
import com.google.cloud.Timestamp;
import com.google.cloud.firestore.CollectionReference;
import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FirestoreNotificationRepositoryTest {

  private static final String DOCUMENT_ID = "afad-123456";

  @Mock private Firestore firestore;
  @Mock private CollectionReference collection;
  @Mock private DocumentReference documentReference;
  @Mock private DocumentSnapshot documentSnapshot;
  @Mock private ApiFuture<DocumentSnapshot> future;

  private FirestoreNotificationRepository repository;

  @BeforeEach
  void setUp() {
    FirestoreProperties properties =
        new FirestoreProperties(true, "test-project", Duration.ofSeconds(5));

    repository = new FirestoreNotificationRepository(firestore, properties);
  }

  private void mockDocumentLookup() throws Exception {
    when(firestore.collection("notified_earthquakes")).thenReturn(collection);
    when(collection.document(DOCUMENT_ID)).thenReturn(documentReference);
    when(documentReference.get()).thenReturn(future);
  }

  @Test
  void findByIdShouldReturnEmptyWhenDocumentDoesNotExist() throws Exception {
    mockDocumentLookup();

    when(future.get(5000L, TimeUnit.MILLISECONDS)).thenReturn(documentSnapshot);
    when(documentSnapshot.exists()).thenReturn(false);

    Optional<NotificationRecord> result = repository.findById(DOCUMENT_ID);

    assertTrue(result.isEmpty());
  }

  @Test
  void findByIdShouldReturnRecordWhenDocumentExists() throws Exception {
    mockDocumentLookup();

    Instant eventTime = Instant.parse("2026-10-12T11:00:00Z");
    Instant createdAt = Instant.parse("2026-10-12T11:01:00Z");
    Instant notifiedAt = Instant.parse("2026-10-12T11:01:02Z");
    Instant expiresAt = Instant.parse("2026-11-11T11:01:00Z");

    when(future.get(5000L, TimeUnit.MILLISECONDS)).thenReturn(documentSnapshot);

    when(documentSnapshot.exists()).thenReturn(true);
    when(documentSnapshot.getId()).thenReturn(DOCUMENT_ID);

    when(documentSnapshot.getString("source")).thenReturn("AFAD");

    when(documentSnapshot.getString("sourceEventId")).thenReturn("123456");

    when(documentSnapshot.getString("status")).thenReturn("SENT");

    when(documentSnapshot.getString("claimToken")).thenReturn("claim-1");

    when(documentSnapshot.getString("deliveryOutcome")).thenReturn("CONFIRMED_SENT");

    when(documentSnapshot.getDouble("magnitude")).thenReturn(4.5);

    when(documentSnapshot.getLong("attemptCount")).thenReturn(1L);

    when(documentSnapshot.getTimestamp("eventTime"))
        .thenReturn(Timestamp.ofTimeSecondsAndNanos(eventTime.getEpochSecond(), 0));

    when(documentSnapshot.getTimestamp("createdAt"))
        .thenReturn(Timestamp.ofTimeSecondsAndNanos(createdAt.getEpochSecond(), 0));

    when(documentSnapshot.getTimestamp("notifiedAt"))
        .thenReturn(Timestamp.ofTimeSecondsAndNanos(notifiedAt.getEpochSecond(), 0));

    when(documentSnapshot.getTimestamp("expiresAt"))
        .thenReturn(Timestamp.ofTimeSecondsAndNanos(expiresAt.getEpochSecond(), 0));

    Optional<NotificationRecord> result = repository.findById(DOCUMENT_ID);

    assertTrue(result.isPresent());

    NotificationRecord record = result.orElseThrow();

    assertAll(
        () -> assertEquals(DOCUMENT_ID, record.documentId()),
        () -> assertEquals("AFAD", record.source()),
        () -> assertEquals("123456", record.sourceEventId()),
        () -> assertEquals(eventTime, record.eventTime()),
        () -> assertEquals(4.5, record.magnitude()),
        () -> assertEquals(NotificationStatus.SENT, record.status()),
        () -> assertEquals(createdAt, record.createdAt()),
        () -> assertEquals(notifiedAt, record.notifiedAt()),
        () -> assertEquals(expiresAt, record.expiresAt()),
        () -> assertEquals(1, record.attemptCount()),
        () -> assertNull(record.leaseUntil()),
        () -> assertEquals("claim-1", record.claimToken()),
        () -> assertEquals(NotificationDeliveryOutcome.CONFIRMED_SENT, record.deliveryOutcome()),
        () -> assertNull(record.nextRetryAt()));
  }

  @Test
  void findByIdShouldRejectBlankDocumentId() {
    assertAll(
        () -> assertThrows(IllegalArgumentException.class, () -> repository.findById(null)),
        () -> assertThrows(IllegalArgumentException.class, () -> repository.findById("")),
        () -> assertThrows(IllegalArgumentException.class, () -> repository.findById("   ")));

    verifyNoInteractions(firestore);
  }

  @Test
  void findByIdShouldThrowPersistenceExceptionOnTimeout() throws Exception {
    mockDocumentLookup();

    when(future.get(5000L, TimeUnit.MILLISECONDS))
        .thenThrow(new TimeoutException("Firestore timeout"));

    FirestorePersistenceException exception =
        assertThrows(FirestorePersistenceException.class, () -> repository.findById(DOCUMENT_ID));

    assertInstanceOf(TimeoutException.class, exception.getCause());
  }

  @Test
  void findByIdShouldThrowPersistenceExceptionOnExecutionFailure() throws Exception {
    mockDocumentLookup();

    ExecutionException failure =
        new ExecutionException("Firestore unavailable", new IllegalStateException());

    when(future.get(5000L, TimeUnit.MILLISECONDS)).thenThrow(failure);

    FirestorePersistenceException exception =
        assertThrows(FirestorePersistenceException.class, () -> repository.findById(DOCUMENT_ID));

    assertSame(failure, exception.getCause());
  }

  @Test
  void findByIdShouldRestoreInterruptFlag() throws Exception {
    mockDocumentLookup();

    when(future.get(5000L, TimeUnit.MILLISECONDS))
        .thenThrow(new InterruptedException("Interrupted"));

    try {
      FirestorePersistenceException exception =
          assertThrows(FirestorePersistenceException.class, () -> repository.findById(DOCUMENT_ID));

      assertInstanceOf(InterruptedException.class, exception.getCause());
      assertTrue(Thread.currentThread().isInterrupted());
    } finally {
      Thread.interrupted();
    }
  }

  @Test
  void findByIdShouldRejectInvalidDocumentData() throws Exception {
    mockDocumentLookup();

    when(future.get(5000L, TimeUnit.MILLISECONDS)).thenReturn(documentSnapshot);
    when(documentSnapshot.exists()).thenReturn(true);
    when(documentSnapshot.getString("status")).thenReturn("INVALID");

    FirestorePersistenceException exception =
        assertThrows(FirestorePersistenceException.class, () -> repository.findById(DOCUMENT_ID));

    assertNotNull(exception.getCause());
  }
}
