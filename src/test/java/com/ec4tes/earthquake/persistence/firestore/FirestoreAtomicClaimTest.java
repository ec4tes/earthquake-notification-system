package com.ec4tes.earthquake.persistence.firestore;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.ec4tes.earthquake.notification.repository.ClaimResult;
import com.ec4tes.earthquake.notification.repository.ClaimStatus;
import com.ec4tes.earthquake.notification.repository.NotificationClaimPolicy;
import com.ec4tes.earthquake.notification.repository.NotificationRecord;
import com.ec4tes.earthquake.notification.repository.NotificationStatus;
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
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FirestoreAtomicClaimTest {

  private static final String DOCUMENT_ID = "afad-123456";
  private static final String CLAIM_TOKEN = "claim-123";
  private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");

  @Mock private Firestore firestore;
  @Mock private CollectionReference collection;
  @Mock private DocumentReference reference;
  @Mock private DocumentSnapshot snapshot;
  @Mock private Transaction transaction;

  private FirestoreNotificationRepository repository;
  private NotificationClaimPolicy policy;

  @BeforeEach
  void setUp() {
    FirestoreProperties properties =
        new FirestoreProperties(true, "test-project", Duration.ofSeconds(5));

    repository = new FirestoreNotificationRepository(firestore, properties);

    policy = new NotificationClaimPolicy(Duration.ofMinutes(2), Duration.ofMinutes(1), 3);
  }

  private NotificationRecord validRecord() {
    return new NotificationRecord(
        DOCUMENT_ID,
        "AFAD",
        "123456",
        NOW.minusSeconds(60),
        4.5,
        NotificationStatus.PENDING,
        NOW,
        null,
        NOW.plus(Duration.ofDays(30)),
        1,
        NOW.plus(Duration.ofMinutes(2)),
        CLAIM_TOKEN);
  }

  private void mockTransaction() throws Exception {
    when(firestore.collection("notified_earthquakes")).thenReturn(collection);

    when(collection.document(DOCUMENT_ID)).thenReturn(reference);

    when(transaction.get(reference)).thenReturn(ApiFutures.immediateFuture(snapshot));

    when(firestore.runTransaction(
            org.mockito.ArgumentMatchers.<Transaction.Function<ClaimResult>>any()))
        .thenAnswer(
            invocation -> {
              Transaction.Function<ClaimResult> function = invocation.getArgument(0);

              ClaimResult result = function.updateCallback(transaction);

              return ApiFutures.immediateFuture(result);
            });
  }

  private void mockExisting(String status, long attempts) {

    when(snapshot.exists()).thenReturn(true);
    when(snapshot.getString("status")).thenReturn(status);

    if (!"SENT".equals(status)) {
      when(snapshot.getLong("attemptCount")).thenReturn(attempts);
    }
  }

  @Test
  void shouldAcquireNewNotification() throws Exception {
    mockTransaction();

    when(snapshot.exists()).thenReturn(false);

    ClaimResult result = repository.claim(validRecord(), policy, NOW);

    assertTrue(result.acquired());
    assertEquals(ClaimStatus.ACQUIRED, result.status());
    assertEquals(CLAIM_TOKEN, result.claimToken());

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);

    verify(transaction).create(eq(reference), captor.capture());

    Map<String, Object> data = captor.getValue();

    assertEquals("PENDING", data.get("status"));
    assertEquals(1, data.get("attemptCount"));
    assertEquals(CLAIM_TOKEN, data.get("claimToken"));
    assertEquals(
        Timestamp.ofTimeSecondsAndNanos(NOW.plus(Duration.ofMinutes(2)).getEpochSecond(), 0),
        data.get("leaseUntil"));
  }

  @Test
  void shouldRejectAlreadySentNotification() throws Exception {

    mockTransaction();
    mockExisting("SENT", 1);

    ClaimResult result = repository.claim(validRecord(), policy, NOW);

    assertEquals(ClaimStatus.ALREADY_SENT, result.status());
    assertFalse(result.acquired());
    assertNull(result.claimToken());

    verify(transaction, never()).create(eq(reference), anyMap());
    verify(transaction, never()).update(eq(reference), anyMap());
  }

  @Test
  void shouldRejectActivePendingClaim() throws Exception {

    mockTransaction();
    mockExisting("PENDING", 1);

    when(snapshot.getTimestamp("leaseUntil"))
        .thenReturn(Timestamp.ofTimeSecondsAndNanos(NOW.plusSeconds(60).getEpochSecond(), 0));

    ClaimResult result = repository.claim(validRecord(), policy, NOW);

    assertEquals(ClaimStatus.ALREADY_CLAIMED, result.status());

    verify(transaction, never()).update(eq(reference), anyMap());
  }

  @Test
  void shouldRecoverExpiredPendingWhenSendingNeverStarted() throws Exception {

    mockTransaction();
    mockExisting("PENDING", 1);

    when(snapshot.getTimestamp("leaseUntil"))
        .thenReturn(Timestamp.ofTimeSecondsAndNanos(NOW.minusSeconds(60).getEpochSecond(), 0));

    when(snapshot.getString("deliveryOutcome")).thenReturn("NOT_ATTEMPTED");

    ClaimResult result = repository.claim(validRecord(), policy, NOW);

    assertTrue(result.acquired());
    assertEquals(ClaimStatus.ACQUIRED, result.status());
    assertEquals(CLAIM_TOKEN, result.claimToken());

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);

    verify(transaction).update(eq(reference), captor.capture());

    Map<String, Object> updates = captor.getValue();

    assertEquals("PENDING", updates.get("status"));
    assertEquals(2L, updates.get("attemptCount"));
    assertEquals(CLAIM_TOKEN, updates.get("claimToken"));
    assertEquals("NOT_ATTEMPTED", updates.get("deliveryOutcome"));
    assertNull(updates.get("nextRetryAt"));
  }

  @Test
  void shouldRejectWhenRetryLimitReached() throws Exception {

    mockTransaction();
    mockExisting("FAILED", 3);

    ClaimResult result = repository.claim(validRecord(), policy, NOW);

    assertEquals(ClaimStatus.RETRY_LIMIT_REACHED, result.status());

    verify(transaction, never()).update(eq(reference), anyMap());
  }

  @Test
  void shouldWrapFirestoreTimeout() throws Exception {

    when(firestore.collection("notified_earthquakes")).thenReturn(collection);
    when(collection.document(DOCUMENT_ID)).thenReturn(reference);

    @SuppressWarnings("unchecked")
    ApiFuture<ClaimResult> future = mock(ApiFuture.class);

    when(firestore.runTransaction(
            org.mockito.ArgumentMatchers.<Transaction.Function<ClaimResult>>any()))
        .thenReturn(future);

    when(future.get(5000L, TimeUnit.MILLISECONDS)).thenThrow(new TimeoutException("Timeout"));

    FirestorePersistenceException exception =
        assertThrows(
            FirestorePersistenceException.class,
            () -> repository.claim(validRecord(), policy, NOW));

    assertInstanceOf(TimeoutException.class, exception.getCause());
  }

  @Test
  void shouldRetryConfirmedFailureWhenReady() throws Exception {
    mockTransaction();
    mockExisting("FAILED", 1);

    when(snapshot.getString("deliveryOutcome")).thenReturn("CONFIRMED_NOT_SENT");

    when(snapshot.getTimestamp("nextRetryAt"))
        .thenReturn(Timestamp.ofTimeSecondsAndNanos(NOW.minusSeconds(30).getEpochSecond(), 0));

    ClaimResult result = repository.claim(validRecord(), policy, NOW);

    assertTrue(result.acquired());
    assertEquals(ClaimStatus.ACQUIRED, result.status());
    assertEquals(CLAIM_TOKEN, result.claimToken());

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);

    verify(transaction).update(eq(reference), captor.capture());

    Map<String, Object> updates = captor.getValue();

    assertEquals("PENDING", updates.get("status"));
    assertEquals(2L, updates.get("attemptCount"));
    assertEquals(CLAIM_TOKEN, updates.get("claimToken"));
    assertEquals("NOT_ATTEMPTED", updates.get("deliveryOutcome"));
    assertNull(updates.get("nextRetryAt"));
  }

  @Test
  void shouldRejectRetryWhenDeliveryOutcomeIsUnknown() throws Exception {

    mockTransaction();
    mockExisting("FAILED", 1);

    when(snapshot.getString("deliveryOutcome")).thenReturn("UNKNOWN");

    ClaimResult result = repository.claim(validRecord(), policy, NOW);

    assertEquals(ClaimStatus.RETRY_NOT_ALLOWED, result.status());
    assertFalse(result.acquired());

    verify(transaction, never()).update(eq(reference), anyMap());
  }

  @Test
  void shouldRejectRetryBeforeScheduledTime() throws Exception {

    mockTransaction();
    mockExisting("FAILED", 1);

    when(snapshot.getString("deliveryOutcome")).thenReturn("CONFIRMED_NOT_SENT");

    when(snapshot.getTimestamp("nextRetryAt"))
        .thenReturn(Timestamp.ofTimeSecondsAndNanos(NOW.plusSeconds(60).getEpochSecond(), 0));

    ClaimResult result = repository.claim(validRecord(), policy, NOW);

    assertEquals(ClaimStatus.RETRY_NOT_ALLOWED, result.status());
    assertFalse(result.acquired());

    verify(transaction, never()).update(eq(reference), anyMap());
  }

  @Test
  void shouldNotRecoverExpiredPendingWhenSendingStarted() throws Exception {

    mockTransaction();
    mockExisting("PENDING", 1);

    when(snapshot.getTimestamp("leaseUntil"))
        .thenReturn(Timestamp.ofTimeSecondsAndNanos(NOW.minusSeconds(60).getEpochSecond(), 0));

    when(snapshot.getString("deliveryOutcome")).thenReturn("SENDING");

    ClaimResult result = repository.claim(validRecord(), policy, NOW);

    assertEquals(ClaimStatus.RETRY_NOT_ALLOWED, result.status());

    assertFalse(result.acquired());

    verify(transaction, never()).update(eq(reference), anyMap());
  }
}
