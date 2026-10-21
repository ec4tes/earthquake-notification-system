package com.ec4tes.earthquake.persistence.firestore;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.ec4tes.earthquake.persistence.exception.FirestorePersistenceException;
import com.ec4tes.earthquake.persistence.firestore.config.FirestoreProperties;
import com.google.api.core.ApiFuture;
import com.google.api.core.ApiFutures;
import com.google.cloud.Timestamp;
import com.google.cloud.firestore.CollectionReference;
import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.Transaction;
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
class FirestoreNotificationStatusTest {

  private static final String DOCUMENT_ID = "afad-123456";
  private static final String CLAIM_TOKEN = "claim-123";
  private static final Instant NOTIFIED_AT = Instant.parse("2026-10-21T12:00:00Z");

  @Mock private Firestore firestore;
  @Mock private CollectionReference collection;
  @Mock private DocumentReference reference;
  @Mock private DocumentSnapshot snapshot;
  @Mock private Transaction transaction;

  private FirestoreNotificationRepository repository;

  @BeforeEach
  void setUp() {
    FirestoreProperties properties =
        new FirestoreProperties(true, "test-project", Duration.ofSeconds(5));

    repository = new FirestoreNotificationRepository(firestore, properties);
  }

  private void mockReference() {
    when(firestore.collection("notified_earthquakes")).thenReturn(collection);

    when(collection.document(DOCUMENT_ID)).thenReturn(reference);
  }

  private void mockTransaction(boolean exists, String status, String claimToken) throws Exception {

    mockReference();

    when(transaction.get(reference)).thenReturn(ApiFutures.immediateFuture(snapshot));

    when(snapshot.exists()).thenReturn(exists);

    if (exists) {
      when(snapshot.getString("claimToken")).thenReturn(claimToken);

      if (CLAIM_TOKEN.equals(claimToken)) {
        when(snapshot.getString("status")).thenReturn(status);
      }
    }

    when(firestore.runTransaction(org.mockito.ArgumentMatchers.<Transaction.Function<Void>>any()))
        .thenAnswer(
            invocation -> {
              Transaction.Function<Void> function = invocation.getArgument(0);

              function.updateCallback(transaction);

              return ApiFutures.<Void>immediateFuture(null);
            });
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> captureUpdates() {

    ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);

    verify(transaction).update(eq(reference), captor.capture());

    return captor.getValue();
  }

  @Test
  void markAsSentShouldUpdatePendingRecord() throws Exception {

    mockTransaction(true, "PENDING", CLAIM_TOKEN);

    repository.markAsSent(DOCUMENT_ID, CLAIM_TOKEN, NOTIFIED_AT);

    Map<String, Object> updates = captureUpdates();

    assertAll(
        () -> assertEquals("SENT", updates.get("status")),
        () -> assertNull(updates.get("leaseUntil")),
        () ->
            assertEquals(
                Timestamp.ofTimeSecondsAndNanos(
                    NOTIFIED_AT.getEpochSecond(), NOTIFIED_AT.getNano()),
                updates.get("notifiedAt")));

    verify(firestore).runTransaction(any());
  }

  @Test
  void markAsFailedShouldUpdatePendingRecord() throws Exception {

    mockTransaction(true, "PENDING", CLAIM_TOKEN);

    repository.markAsFailed(DOCUMENT_ID, CLAIM_TOKEN);

    Map<String, Object> updates = captureUpdates();

    assertEquals("FAILED", updates.get("status"));
    assertNull(updates.get("leaseUntil"));

    assertFalse(updates.containsKey("notifiedAt"));
  }

  @Test
  void markAsSentShouldFailWhenDocumentDoesNotExist() throws Exception {

    mockTransaction(false, null, null);

    FirestorePersistenceException exception =
        assertThrows(
            FirestorePersistenceException.class,
            () -> repository.markAsSent(DOCUMENT_ID, CLAIM_TOKEN, NOTIFIED_AT));

    assertInstanceOf(IllegalStateException.class, exception.getCause());

    verify(transaction, never()).update(eq(reference), anyMap());
  }

  @Test
  void markAsSentShouldRejectClaimTokenMismatch() throws Exception {

    mockTransaction(true, "PENDING", "other-claim");

    FirestorePersistenceException exception =
        assertThrows(
            FirestorePersistenceException.class,
            () -> repository.markAsSent(DOCUMENT_ID, CLAIM_TOKEN, NOTIFIED_AT));

    assertInstanceOf(IllegalStateException.class, exception.getCause());

    verify(transaction, never()).update(eq(reference), anyMap());
  }

  @Test
  void markAsSentShouldBeIdempotent() throws Exception {

    mockTransaction(true, "SENT", CLAIM_TOKEN);

    repository.markAsSent(DOCUMENT_ID, CLAIM_TOKEN, NOTIFIED_AT);

    verify(transaction, never()).update(eq(reference), anyMap());
  }

  @Test
  void markAsFailedShouldBeIdempotent() throws Exception {

    mockTransaction(true, "FAILED", CLAIM_TOKEN);

    repository.markAsFailed(DOCUMENT_ID, CLAIM_TOKEN);

    verify(transaction, never()).update(eq(reference), anyMap());
  }

  @Test
  void markAsFailedShouldRejectSentRecord() throws Exception {

    mockTransaction(true, "SENT", CLAIM_TOKEN);

    assertThrows(
        FirestorePersistenceException.class,
        () -> repository.markAsFailed(DOCUMENT_ID, CLAIM_TOKEN));

    verify(transaction, never()).update(eq(reference), anyMap());
  }

  @Test
  void markAsSentShouldRejectFailedRecord() throws Exception {

    mockTransaction(true, "FAILED", CLAIM_TOKEN);

    assertThrows(
        FirestorePersistenceException.class,
        () -> repository.markAsSent(DOCUMENT_ID, CLAIM_TOKEN, NOTIFIED_AT));

    verify(transaction, never()).update(eq(reference), anyMap());
  }

  @Test
  void markAsSentShouldRejectBlankDocumentId() {

    assertAll(
        () ->
            assertThrows(
                IllegalArgumentException.class,
                () -> repository.markAsSent(null, CLAIM_TOKEN, NOTIFIED_AT)),
        () ->
            assertThrows(
                IllegalArgumentException.class,
                () -> repository.markAsSent(" ", CLAIM_TOKEN, NOTIFIED_AT)));

    verifyNoInteractions(firestore);
  }

  @Test
  void markAsFailedShouldRejectBlankClaimToken() {

    assertAll(
        () ->
            assertThrows(
                IllegalArgumentException.class, () -> repository.markAsFailed(DOCUMENT_ID, null)),
        () ->
            assertThrows(
                IllegalArgumentException.class, () -> repository.markAsFailed(DOCUMENT_ID, " ")));

    verifyNoInteractions(firestore);
  }

  @Test
  void markAsSentShouldRejectNullNotificationTime() {

    assertThrows(
        NullPointerException.class, () -> repository.markAsSent(DOCUMENT_ID, CLAIM_TOKEN, null));

    verifyNoInteractions(firestore);
  }

  @Test
  void markAsSentShouldThrowOnTimeout() throws Exception {

    mockReference();

    @SuppressWarnings("unchecked")
    ApiFuture<Void> future = mock(ApiFuture.class);

    when(firestore.runTransaction(org.mockito.ArgumentMatchers.<Transaction.Function<Void>>any()))
        .thenReturn(future);

    when(future.get(5000L, TimeUnit.MILLISECONDS)).thenThrow(new TimeoutException("Timeout"));

    FirestorePersistenceException exception =
        assertThrows(
            FirestorePersistenceException.class,
            () -> repository.markAsSent(DOCUMENT_ID, CLAIM_TOKEN, NOTIFIED_AT));

    assertInstanceOf(TimeoutException.class, exception.getCause());
  }

  @Test
  void markAsFailedShouldWrapExecutionFailure() throws Exception {

    mockReference();

    @SuppressWarnings("unchecked")
    ApiFuture<Void> future = mock(ApiFuture.class);

    ExecutionException failure =
        new ExecutionException(new IllegalStateException("Firestore unavailable"));

    when(firestore.runTransaction(org.mockito.ArgumentMatchers.<Transaction.Function<Void>>any()))
        .thenReturn(future);

    when(future.get(5000L, TimeUnit.MILLISECONDS)).thenThrow(failure);

    FirestorePersistenceException exception =
        assertThrows(
            FirestorePersistenceException.class,
            () -> repository.markAsFailed(DOCUMENT_ID, CLAIM_TOKEN));

    assertSame(failure, exception.getCause());
  }

  @Test
  void markAsSentShouldRestoreInterruptFlag() throws Exception {

    mockReference();

    @SuppressWarnings("unchecked")
    ApiFuture<Void> future = mock(ApiFuture.class);

    when(firestore.runTransaction(org.mockito.ArgumentMatchers.<Transaction.Function<Void>>any()))
        .thenReturn(future);

    when(future.get(5000L, TimeUnit.MILLISECONDS))
        .thenThrow(new InterruptedException("Interrupted"));

    try {
      FirestorePersistenceException exception =
          assertThrows(
              FirestorePersistenceException.class,
              () -> repository.markAsSent(DOCUMENT_ID, CLAIM_TOKEN, NOTIFIED_AT));

      assertInstanceOf(InterruptedException.class, exception.getCause());

      assertTrue(Thread.currentThread().isInterrupted());

    } finally {
      Thread.interrupted();
    }
  }
}
