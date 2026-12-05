package com.ec4tes.earthquake.job.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ec4tes.earthquake.client.afad.exception.AfadConnectionException;
import com.ec4tes.earthquake.client.telegram.TelegramApiClient;
import com.ec4tes.earthquake.client.telegram.exception.TelegramApiException;
import com.ec4tes.earthquake.config.EarthquakeFilterProperties;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.domain.EarthquakeSource;
import com.ec4tes.earthquake.earthquake.service.EarthquakeProvider;
import com.ec4tes.earthquake.job.domain.EarthquakeCheckResult;
import com.ec4tes.earthquake.job.exception.EarthquakeCheckAlreadyRunningException;
import com.ec4tes.earthquake.job.repository.JobExecutionRecord;
import com.ec4tes.earthquake.job.repository.JobExecutionRepository;
import com.ec4tes.earthquake.job.repository.JobExecutionStatus;
import com.ec4tes.earthquake.job.repository.JobExecutionTrigger;
import com.ec4tes.earthquake.notification.domain.NotificationCandidate;
import com.ec4tes.earthquake.notification.domain.NotificationDecisionResult;
import com.ec4tes.earthquake.notification.formatter.EarthquakeMessageFormatter;
import com.ec4tes.earthquake.notification.repository.ClaimResult;
import com.ec4tes.earthquake.notification.repository.ClaimStatus;
import com.ec4tes.earthquake.notification.repository.NotificationClaimPolicy;
import com.ec4tes.earthquake.notification.repository.NotificationDeliveryOutcome;
import com.ec4tes.earthquake.notification.repository.NotificationRecord;
import com.ec4tes.earthquake.notification.repository.NotificationRepository;
import com.ec4tes.earthquake.notification.service.EarthquakeDocumentIdGenerator;
import com.ec4tes.earthquake.notification.service.NotificationDecisionEngine;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.springframework.beans.factory.ObjectProvider;
import reactor.core.publisher.Mono;

class EarthquakeCheckServiceTest {

  @Mock private EarthquakeProvider earthquakeProvider;

  @Mock private NotificationDecisionEngine notificationDecisionEngine;

  @Mock private EarthquakeMessageFormatter messageFormatter;

  @Mock private TelegramApiClient telegramApiClient;

  @Mock private JobExecutionRepository jobExecutionRepository;

  @Mock private NotificationRepository notificationRepository;

  @Mock private ObjectProvider<NotificationRepository> notificationRepositoryProvider;

  private EarthquakeCheckService service;

  private EarthquakeFilterProperties filterProperties;

  @Test
  void jobCorrelationIsAvailableDuringWorkAndRestoredAfterFailure() {
    org.slf4j.MDC.put("jobId", "outer-context");
    try {
      when(earthquakeProvider.findEarthquakes(any(), any()))
          .thenAnswer(
              call -> {
                String job = org.slf4j.MDC.get("jobId");
                assertNotNull(job);
                org.junit.jupiter.api.Assertions.assertNotEquals("outer-context", job);
                java.util.UUID.fromString(job);
                throw new AfadConnectionException(new RuntimeException("private-secret"));
              });
      doThrow(new RuntimeException("storage also failed")).when(jobExecutionRepository).save(any());
      assertThrows(AfadConnectionException.class, service::runCheck);
      assertEquals("outer-context", org.slf4j.MDC.get("jobId"));
      assertThrows(AfadConnectionException.class, service::runCheck);
    } finally {
      org.slf4j.MDC.remove("jobId");
    }
  }

  @Test
  void noCandidateJobRecordsMetricsAndClearsCorrelation() {
    var registry = new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
    try {
      service.setTelemetry(new com.ec4tes.earthquake.monitoring.JobTelemetry(registry));
      when(earthquakeProvider.findEarthquakes(any(), any())).thenReturn(List.of());
      when(notificationDecisionEngine.evaluate(List.of()))
          .thenReturn(new NotificationDecisionResult(List.of(), 0, 0));
      service.runCheck();
      assertEquals(
          1, registry.get("earthquake.jobs").tag("outcome", "NO_CANDIDATES").counter().count());
      org.junit.jupiter.api.Assertions.assertNull(org.slf4j.MDC.get("jobId"));
    } finally {
      registry.close();
    }
  }

  @BeforeEach
  void setUp() {
    MockitoAnnotations.openMocks(this);

    filterProperties = new EarthquakeFilterProperties(38.3552, 38.3095, 3.0, 200.0, 10);

    when(notificationRepositoryProvider.getIfAvailable()).thenReturn(notificationRepository);

    service = createService();
  }

  private EarthquakeCheckService createService() {
    return new EarthquakeCheckService(
        earthquakeProvider,
        notificationDecisionEngine,
        messageFormatter,
        telegramApiClient,
        filterProperties,
        jobExecutionRepository,
        notificationRepositoryProvider,
        new EarthquakeDocumentIdGenerator());
  }

  private Earthquake createEarthquake(String eventId) {
    return new Earthquake(
        eventId,
        Instant.parse("2026-10-10T12:00:00Z"),
        38.3552,
        38.3095,
        7.5,
        4.2,
        "ML",
        "Malatya",
        EarthquakeSource.AFAD);
  }

  private NotificationCandidate prepareEligibleEarthquake(String eventId) {

    Earthquake earthquake = createEarthquake(eventId);

    NotificationCandidate candidate = new NotificationCandidate(earthquake, 42.0);

    List<Earthquake> earthquakes = List.of(earthquake);

    when(earthquakeProvider.findEarthquakes(any(Instant.class), any(Instant.class)))
        .thenReturn(earthquakes);

    when(notificationDecisionEngine.evaluate(earthquakes))
        .thenReturn(new NotificationDecisionResult(List.of(candidate), 1, 0));

    when(messageFormatter.format(candidate)).thenReturn("formatted earthquake message");

    return candidate;
  }

  private void mockSuccessfulClaim() {
    when(notificationRepository.claim(
            any(NotificationRecord.class), any(NotificationClaimPolicy.class), any(Instant.class)))
        .thenAnswer(
            invocation -> {
              NotificationRecord record = invocation.getArgument(0);

              return ClaimResult.acquired(record.claimToken());
            });
  }

  @Test
  void shouldNotSendTelegramMessageWhenThereAreNoEligibleEarthquakes() {

    Earthquake earthquake = Mockito.mock(Earthquake.class);

    List<Earthquake> earthquakes = List.of(earthquake);

    when(earthquakeProvider.findEarthquakes(any(Instant.class), any(Instant.class)))
        .thenReturn(earthquakes);

    when(notificationDecisionEngine.evaluate(earthquakes))
        .thenReturn(new NotificationDecisionResult(List.of(), 0, 1));

    EarthquakeCheckResult result = service.runCheck();

    assertEquals(1, result.foundCount());
    assertEquals(0, result.eligibleCount());
    assertEquals(0, result.sentCount());
    assertEquals(0, result.failedCount());

    verify(messageFormatter, never()).format(any());

    verify(telegramApiClient, never()).sendMessage(any());

    verify(notificationRepository, never()).claim(any(), any(), any());
  }

  @Test
  void shouldSendTelegramMessageForEligibleEarthquake() {

    NotificationCandidate candidate = prepareEligibleEarthquake("event-1001");

    mockSuccessfulClaim();

    when(telegramApiClient.sendMessage("formatted earthquake message")).thenReturn(Mono.empty());

    EarthquakeCheckResult result = service.runCheck();

    assertEquals(1, result.foundCount());
    assertEquals(1, result.eligibleCount());
    assertEquals(1, result.sentCount());
    assertEquals(0, result.failedCount());

    ArgumentCaptor<NotificationRecord> captor = ArgumentCaptor.forClass(NotificationRecord.class);

    verify(notificationRepository)
        .claim(captor.capture(), any(NotificationClaimPolicy.class), any(Instant.class));

    NotificationRecord record = captor.getValue();

    assertEquals("afad-event-1001", record.documentId());
    assertNotNull(record.claimToken());

    verify(messageFormatter).format(candidate);

    verify(telegramApiClient).sendMessage("formatted earthquake message");

    verify(notificationRepository)
        .markAsSent(eq(record.documentId()), eq(record.claimToken()), any(Instant.class));

    InOrder inOrder = inOrder(notificationRepository, telegramApiClient);

    inOrder.verify(notificationRepository).markAsSending(anyString(), anyString());

    inOrder.verify(telegramApiClient).sendMessage("formatted earthquake message");

    inOrder.verify(notificationRepository).markAsSent(anyString(), anyString(), any(Instant.class));
  }

  @Test
  void shouldNotSendTelegramWhenMarkAsSendingFails() {

    prepareEligibleEarthquake("event-2001");

    mockSuccessfulClaim();

    doThrow(new IllegalStateException("Firestore unavailable"))
        .when(notificationRepository)
        .markAsSending(anyString(), anyString());

    assertThrows(IllegalStateException.class, () -> service.runCheck());

    verify(notificationRepository).markAsSending(anyString(), anyString());

    verify(telegramApiClient, never()).sendMessage(any());

    verify(notificationRepository, never())
        .markAsSent(anyString(), anyString(), any(Instant.class));
  }

  @Test
  void shouldIncreaseFailedCountWhenTelegramSendFails() {

    NotificationCandidate candidate = prepareEligibleEarthquake("event-1002");

    mockSuccessfulClaim();

    when(telegramApiClient.sendMessage("formatted earthquake message"))
        .thenReturn(Mono.error(new TelegramApiException(500)));

    EarthquakeCheckResult result = service.runCheck();

    assertEquals(1, result.foundCount());
    assertEquals(1, result.eligibleCount());
    assertEquals(0, result.sentCount());
    assertEquals(1, result.failedCount());

    ArgumentCaptor<NotificationRecord> captor = ArgumentCaptor.forClass(NotificationRecord.class);

    verify(notificationRepository)
        .claim(captor.capture(), any(NotificationClaimPolicy.class), any(Instant.class));

    NotificationRecord record = captor.getValue();

    verify(messageFormatter).format(candidate);

    verify(telegramApiClient).sendMessage("formatted earthquake message");

    verify(notificationRepository)
        .markAsFailed(
            eq(record.documentId()),
            eq(record.claimToken()),
            eq(NotificationDeliveryOutcome.UNKNOWN),
            isNull());

    verify(notificationRepository, never())
        .markAsSent(anyString(), anyString(), any(Instant.class));
  }

  @Test
  void shouldSkipTelegramWhenClaimIsRejected() {

    prepareEligibleEarthquake("event-1003");

    when(notificationRepository.claim(
            any(NotificationRecord.class), any(NotificationClaimPolicy.class), any(Instant.class)))
        .thenReturn(ClaimResult.rejected(ClaimStatus.ALREADY_SENT));

    EarthquakeCheckResult result = service.runCheck();

    assertEquals(1, result.eligibleCount());
    assertEquals(0, result.sentCount());
    assertEquals(0, result.failedCount());
    assertEquals(JobExecutionStatus.SUCCESS, result.status());
    assertEquals(1, result.skippedCount());

    ArgumentCaptor<JobExecutionRecord> captor = ArgumentCaptor.forClass(JobExecutionRecord.class);

    verify(jobExecutionRepository).save(captor.capture());

    JobExecutionRecord record = captor.getValue();

    assertEquals(JobExecutionStatus.SUCCESS, record.status());
    assertEquals(1, record.candidateCount());
    assertEquals(0, record.notifiedCount());
    assertEquals(1, record.skippedCount());
    assertEquals(0, record.errorCount());

    verify(telegramApiClient, never()).sendMessage(any());

    verify(notificationRepository, never())
        .markAsSent(anyString(), anyString(), any(Instant.class));
  }

  @Test
  void shouldNotSendWhenNotificationRepositoryIsUnavailable() {

    prepareEligibleEarthquake("event-1004");

    when(notificationRepositoryProvider.getIfAvailable()).thenReturn(null);

    EarthquakeCheckService serviceWithoutRepository = createService();

    IllegalStateException exception =
        assertThrows(IllegalStateException.class, serviceWithoutRepository::runCheck);

    assertEquals(
        "Notification repository is unavailable; " + "Telegram sending is disabled",
        exception.getMessage());

    verify(telegramApiClient, never()).sendMessage(any());
  }

  @Test
  void shouldNotSendWhenClaimFails() {

    prepareEligibleEarthquake("event-1005");

    when(notificationRepository.claim(
            any(NotificationRecord.class), any(NotificationClaimPolicy.class), any(Instant.class)))
        .thenThrow(new IllegalStateException("Firestore unavailable"));

    assertThrows(IllegalStateException.class, service::runCheck);

    verify(telegramApiClient, never()).sendMessage(any());
  }

  @Test
  void shouldRejectSecondCheckWhenAnotherCheckIsRunning() throws Exception {

    CountDownLatch providerStarted = new CountDownLatch(1);
    CountDownLatch releaseProvider = new CountDownLatch(1);

    when(earthquakeProvider.findEarthquakes(any(Instant.class), any(Instant.class)))
        .thenAnswer(
            invocation -> {
              providerStarted.countDown();
              releaseProvider.await();
              return List.of();
            });

    when(notificationDecisionEngine.evaluate(List.of()))
        .thenReturn(new NotificationDecisionResult(List.of(), 0, 0));

    ExecutorService executor = Executors.newSingleThreadExecutor();

    try {
      Future<EarthquakeCheckResult> firstCall = executor.submit(() -> service.runCheck());

      providerStarted.await();

      assertThrows(EarthquakeCheckAlreadyRunningException.class, service::runCheck);

      releaseProvider.countDown();

      EarthquakeCheckResult firstResult = firstCall.get();

      assertEquals(0, firstResult.foundCount());
      assertEquals(0, firstResult.eligibleCount());
      assertEquals(0, firstResult.sentCount());
      assertEquals(0, firstResult.failedCount());

    } finally {
      releaseProvider.countDown();
      executor.shutdownNow();
    }
  }

  @Test
  void shouldPropagateAfadClientException() {

    AfadConnectionException afadException =
        new AfadConnectionException(new RuntimeException("connection failed"));

    when(earthquakeProvider.findEarthquakes(any(Instant.class), any(Instant.class)))
        .thenThrow(afadException);

    AfadConnectionException thrown = assertThrows(AfadConnectionException.class, service::runCheck);

    assertEquals(afadException, thrown);

    verify(notificationDecisionEngine, never()).evaluate(any());

    verify(telegramApiClient, never()).sendMessage(any());
  }

  @Test
  void shouldSaveSuccessfulJobExecution() {

    when(earthquakeProvider.findEarthquakes(any(Instant.class), any(Instant.class)))
        .thenReturn(List.of());

    when(notificationDecisionEngine.evaluate(List.of()))
        .thenReturn(new NotificationDecisionResult(List.of(), 0, 0));

    EarthquakeCheckResult result = service.runCheck();

    ArgumentCaptor<JobExecutionRecord> captor = ArgumentCaptor.forClass(JobExecutionRecord.class);

    verify(jobExecutionRepository).save(captor.capture());

    JobExecutionRecord record = captor.getValue();

    assertEquals(result.jobId(), record.jobId());
    assertEquals(JobExecutionStatus.SUCCESS, record.status());
    assertEquals(JobExecutionTrigger.MANUAL, record.trigger());
    assertEquals(0, record.fetchedCount());
    assertEquals(0, record.notifiedCount());
    assertEquals(0, record.errorCount());

    assertEquals(record.finishedAt().plusSeconds(7 * 24 * 60 * 60), record.expiresAt());
  }

  @Test
  void shouldSaveFailedJobExecutionWhenAfadFails() {

    AfadConnectionException afadException =
        new AfadConnectionException(new RuntimeException("connection failed"));

    when(earthquakeProvider.findEarthquakes(any(Instant.class), any(Instant.class)))
        .thenThrow(afadException);

    assertThrows(AfadConnectionException.class, () -> service.runCheck());

    ArgumentCaptor<JobExecutionRecord> captor = ArgumentCaptor.forClass(JobExecutionRecord.class);

    verify(jobExecutionRepository).save(captor.capture());

    assertEquals(JobExecutionStatus.FAILED, captor.getValue().status());

    assertEquals("CLIENT", captor.getValue().errorCode());
  }

  @Test
  void shouldFailWhenJobExecutionPersistenceFailsAndAllowNextJob() {

    when(earthquakeProvider.findEarthquakes(any(Instant.class), any(Instant.class)))
        .thenReturn(List.of());

    when(notificationDecisionEngine.evaluate(List.of()))
        .thenReturn(new NotificationDecisionResult(List.of(), 0, 0));

    doThrow(new RuntimeException("Persistence unavailable"))
        .when(jobExecutionRepository)
        .save(any(JobExecutionRecord.class));

    assertThrows(
        com.ec4tes.earthquake.persistence.exception.FirestorePersistenceException.class,
        service::runCheck);
    org.mockito.Mockito.doNothing()
        .when(jobExecutionRepository)
        .save(any(JobExecutionRecord.class));
    assertEquals(JobExecutionStatus.SUCCESS, service.runCheck().status());
    verify(jobExecutionRepository, org.mockito.Mockito.times(2))
        .save(any(JobExecutionRecord.class));
  }

  @Test
  void shouldContinueProcessingAndSavePartialResultWhenTelegramFails() {

    Earthquake first = createEarthquake("event-3001");
    Earthquake second = createEarthquake("event-3002");

    NotificationCandidate firstCandidate = new NotificationCandidate(first, 42.0);

    NotificationCandidate secondCandidate = new NotificationCandidate(second, 42.0);

    List<Earthquake> earthquakes = List.of(first, second);

    when(earthquakeProvider.findEarthquakes(any(Instant.class), any(Instant.class)))
        .thenReturn(earthquakes);

    when(notificationDecisionEngine.evaluate(earthquakes))
        .thenReturn(new NotificationDecisionResult(List.of(firstCandidate, secondCandidate), 2, 0));

    when(messageFormatter.format(firstCandidate)).thenReturn("first message");

    when(messageFormatter.format(secondCandidate)).thenReturn("second message");

    mockSuccessfulClaim();

    when(telegramApiClient.sendMessage("first message")).thenReturn(Mono.empty());

    when(telegramApiClient.sendMessage("second message"))
        .thenReturn(Mono.error(new TelegramApiException(500)));

    EarthquakeCheckResult result = service.runCheck();

    assertEquals(JobExecutionStatus.PARTIAL, result.status());
    assertEquals(2, result.foundCount());
    assertEquals(2, result.eligibleCount());
    assertEquals(1, result.sentCount());
    assertEquals(0, result.skippedCount());
    assertEquals(1, result.failedCount());

    verify(notificationRepository)
        .markAsSent(eq("afad-event-3001"), anyString(), any(Instant.class));

    verify(notificationRepository)
        .markAsFailed(
            eq("afad-event-3002"), anyString(), eq(NotificationDeliveryOutcome.UNKNOWN), isNull());

    ArgumentCaptor<JobExecutionRecord> captor = ArgumentCaptor.forClass(JobExecutionRecord.class);

    verify(jobExecutionRepository).save(captor.capture());

    JobExecutionRecord record = captor.getValue();

    assertEquals(result.jobId(), record.jobId());
    assertEquals(JobExecutionStatus.PARTIAL, record.status());
    assertEquals(2, record.fetchedCount());
    assertEquals(2, record.candidateCount());
    assertEquals(1, record.notifiedCount());
    assertEquals(0, record.skippedCount());
    assertEquals(1, record.errorCount());
    assertEquals("TELEGRAM_SEND_FAILED", record.errorCode());
  }

  @Test
  void shouldContinueWithNextEarthquakeAfterTelegramFailure() {

    Earthquake first = createEarthquake("event-4001");
    Earthquake second = createEarthquake("event-4002");

    NotificationCandidate firstCandidate = new NotificationCandidate(first, 42.0);

    NotificationCandidate secondCandidate = new NotificationCandidate(second, 42.0);

    List<Earthquake> earthquakes = List.of(first, second);

    when(earthquakeProvider.findEarthquakes(any(Instant.class), any(Instant.class)))
        .thenReturn(earthquakes);

    when(notificationDecisionEngine.evaluate(earthquakes))
        .thenReturn(new NotificationDecisionResult(List.of(firstCandidate, secondCandidate), 2, 0));

    when(messageFormatter.format(firstCandidate)).thenReturn("first message");

    when(messageFormatter.format(secondCandidate)).thenReturn("second message");

    mockSuccessfulClaim();

    when(telegramApiClient.sendMessage("first message"))
        .thenReturn(Mono.error(new TelegramApiException(500)));

    when(telegramApiClient.sendMessage("second message")).thenReturn(Mono.empty());

    EarthquakeCheckResult result = service.runCheck();

    assertEquals(JobExecutionStatus.PARTIAL, result.status());
    assertEquals(1, result.sentCount());
    assertEquals(1, result.failedCount());
    assertEquals(0, result.skippedCount());

    InOrder order = inOrder(telegramApiClient);

    order.verify(telegramApiClient).sendMessage("first message");
    order.verify(telegramApiClient).sendMessage("second message");

    verify(notificationRepository)
        .markAsFailed(
            eq("afad-event-4001"), anyString(), eq(NotificationDeliveryOutcome.UNKNOWN), isNull());

    verify(notificationRepository)
        .markAsSent(eq("afad-event-4002"), anyString(), any(Instant.class));
  }
}
