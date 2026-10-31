package com.ec4tes.earthquake.persistence.firestore;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.ec4tes.earthquake.notification.repository.ClaimResult;
import com.ec4tes.earthquake.notification.repository.ClaimStatus;
import com.ec4tes.earthquake.notification.repository.NotificationClaimPolicy;
import com.ec4tes.earthquake.notification.repository.NotificationRecord;
import com.ec4tes.earthquake.notification.repository.NotificationStatus;
import com.ec4tes.earthquake.persistence.firestore.config.FirestoreProperties;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.FirestoreOptions;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class FirestoreClaimConcurrencyIntegrationTest {

  @Test
  void onlyOneConcurrentJobShouldClaimSameEarthquake() throws Exception {

    String emulatorHost = System.getenv("FIRESTORE_EMULATOR_HOST");

    assumeTrue(
        "127.0.0.1:8080".equals(emulatorHost),
        "This integration test requires the local Firestore emulator");

    Firestore firestore =
        FirestoreOptions.newBuilder()
            .setProjectId("demo-earthquake-notification")
            .setEmulatorHost(emulatorHost)
            .build()
            .getService();

    String documentId = "afad-test-" + UUID.randomUUID();

    ExecutorService executor = Executors.newFixedThreadPool(2);

    try {
      FirestoreProperties properties =
          new FirestoreProperties(true, "demo-earthquake-notification", Duration.ofSeconds(15));

      FirestoreNotificationRepository repository =
          new FirestoreNotificationRepository(firestore, properties);

      NotificationClaimPolicy policy =
          new NotificationClaimPolicy(Duration.ofMinutes(2), Duration.ofMinutes(1), 3);

      Instant now = Instant.now();

      CountDownLatch ready = new CountDownLatch(2);
      CountDownLatch start = new CountDownLatch(1);

      Callable<ClaimResult> job =
          () -> {
            ready.countDown();

            if (!start.await(10, TimeUnit.SECONDS)) {
              throw new IllegalStateException("Concurrent start timed out");
            }

            String claimToken = UUID.randomUUID().toString();

            NotificationRecord record =
                new NotificationRecord(
                    documentId,
                    "AFAD",
                    "test-event",
                    now.minusSeconds(30),
                    4.5,
                    NotificationStatus.PENDING,
                    now,
                    null,
                    now.plus(Duration.ofDays(30)),
                    1,
                    now.plus(policy.leaseDuration()),
                    claimToken);

            return repository.claim(record, policy, now);
          };

      Future<ClaimResult> first = executor.submit(job);
      Future<ClaimResult> second = executor.submit(job);

      assertTrue(ready.await(10, TimeUnit.SECONDS), "Both jobs must be ready");

      start.countDown();

      ClaimResult firstResult = first.get(30, TimeUnit.SECONDS);

      ClaimResult secondResult = second.get(30, TimeUnit.SECONDS);

      List<ClaimResult> results = List.of(firstResult, secondResult);

      long acquiredCount = results.stream().filter(ClaimResult::acquired).count();

      assertEquals(1, acquiredCount, "Only one job must acquire the notification");

      assertEquals(
          1,
          results.stream()
              .filter(result -> result.status() == ClaimStatus.ALREADY_CLAIMED)
              .count());

      ClaimResult winner = results.stream().filter(ClaimResult::acquired).findFirst().orElseThrow();

      repository.markAsSent(documentId, winner.claimToken(), Instant.now());

      NotificationRecord thirdAttempt =
          new NotificationRecord(
              documentId,
              "AFAD",
              "test-event",
              now.minusSeconds(30),
              4.5,
              NotificationStatus.PENDING,
              now,
              null,
              now.plus(Duration.ofDays(30)),
              1,
              now.plus(policy.leaseDuration()),
              UUID.randomUUID().toString());

      ClaimResult afterSent = repository.claim(thirdAttempt, policy, Instant.now());

      assertEquals(ClaimStatus.ALREADY_SENT, afterSent.status());

    } finally {
      executor.shutdownNow();

      try {
        firestore
            .collection("notified_earthquakes")
            .document(documentId)
            .delete()
            .get(10, TimeUnit.SECONDS);
      } finally {
        firestore.close();
      }
    }
  }
}
