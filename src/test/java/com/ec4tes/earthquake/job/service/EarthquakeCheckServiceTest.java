package com.ec4tes.earthquake.job.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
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
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class EarthquakeCheckServiceTest {

  @Mock private EarthquakeProvider earthquakeProvider;

  @Mock private NotificationDecisionEngine notificationDecisionEngine;

  @Mock private EarthquakeMessageFormatter messageFormatter;

  @Mock private TelegramApiClient telegramApiClient;

  @Mock private JobExecutionRepository jobExecutionRepository;

  private EarthquakeCheckService service;

  @BeforeEach
  void setUp() {

    MockitoAnnotations.openMocks(this);

    EarthquakeFilterProperties filterProperties =
        new EarthquakeFilterProperties(38.3552, 38.3095, 3.0, 200.0, 10);

    service =
        new EarthquakeCheckService(
            earthquakeProvider,
            notificationDecisionEngine,
            messageFormatter,
            telegramApiClient,
            filterProperties,
            jobExecutionRepository);
  }

  @Test
  void shouldNotSendTelegramMessageWhenThereAreNoEligibleEarthquakes() {

    Earthquake earthquake = org.mockito.Mockito.mock(Earthquake.class);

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
  }

  @Test
  void shouldSendTelegramMessageForEligibleEarthquake() {

    Earthquake earthquake =
        new Earthquake(
            "event-1001",
            Instant.parse("2026-10-10T12:00:00Z"),
            38.3552,
            38.3095,
            7.5,
            4.2,
            "ML",
            "Malatya",
            com.ec4tes.earthquake.earthquake.domain.EarthquakeSource.AFAD);

    NotificationCandidate candidate = new NotificationCandidate(earthquake, 42.0);

    List<Earthquake> earthquakes = List.of(earthquake);

    when(earthquakeProvider.findEarthquakes(any(Instant.class), any(Instant.class)))
        .thenReturn(earthquakes);

    when(notificationDecisionEngine.evaluate(earthquakes))
        .thenReturn(new NotificationDecisionResult(List.of(candidate), 1, 0));

    when(messageFormatter.format(candidate)).thenReturn("formatted earthquake message");

    when(telegramApiClient.sendMessage("formatted earthquake message"))
        .thenReturn(reactor.core.publisher.Mono.empty());

    EarthquakeCheckResult result = service.runCheck();

    assertEquals(1, result.foundCount());
    assertEquals(1, result.eligibleCount());
    assertEquals(1, result.sentCount());
    assertEquals(0, result.failedCount());

    verify(messageFormatter).format(candidate);
    verify(telegramApiClient).sendMessage("formatted earthquake message");
  }

  @Test
  void shouldIncreaseFailedCountWhenTelegramSendFails() {

    Earthquake earthquake =
        new Earthquake(
            "event-1002",
            Instant.parse("2026-10-10T12:05:00Z"),
            38.3552,
            38.3095,
            7.5,
            4.2,
            "ML",
            "Malatya",
            EarthquakeSource.AFAD);

    NotificationCandidate candidate = new NotificationCandidate(earthquake, 42.0);

    List<Earthquake> earthquakes = List.of(earthquake);

    when(earthquakeProvider.findEarthquakes(any(Instant.class), any(Instant.class)))
        .thenReturn(earthquakes);

    when(notificationDecisionEngine.evaluate(earthquakes))
        .thenReturn(new NotificationDecisionResult(List.of(candidate), 1, 0));

    when(messageFormatter.format(candidate)).thenReturn("formatted earthquake message");

    when(telegramApiClient.sendMessage("formatted earthquake message"))
        .thenReturn(reactor.core.publisher.Mono.error(new TelegramApiException(500)));

    EarthquakeCheckResult result = service.runCheck();

    assertEquals(1, result.foundCount());
    assertEquals(1, result.eligibleCount());
    assertEquals(0, result.sentCount());
    assertEquals(1, result.failedCount());

    verify(messageFormatter).format(candidate);
    verify(telegramApiClient).sendMessage("formatted earthquake message");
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

    Future<EarthquakeCheckResult> firstCall = executor.submit(() -> service.runCheck());

    providerStarted.await();

    assertThrows(EarthquakeCheckAlreadyRunningException.class, service::runCheck);

    releaseProvider.countDown();

    EarthquakeCheckResult firstResult = firstCall.get();

    assertEquals(0, firstResult.foundCount());
    assertEquals(0, firstResult.eligibleCount());
    assertEquals(0, firstResult.sentCount());
    assertEquals(0, firstResult.failedCount());

    executor.shutdownNow();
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

    assertEquals("EARTHQUAKE_CHECK_FAILED", captor.getValue().errorCode());
  }

  @Test
  void shouldNotFailWhenJobExecutionPersistenceFails() {

    when(earthquakeProvider.findEarthquakes(any(Instant.class), any(Instant.class)))
        .thenReturn(List.of());

    when(notificationDecisionEngine.evaluate(List.of()))
        .thenReturn(new NotificationDecisionResult(List.of(), 0, 0));

    doThrow(new RuntimeException("Persistence unavailable"))
        .when(jobExecutionRepository)
        .save(any(JobExecutionRecord.class));

    EarthquakeCheckResult result = service.runCheck();

    assertEquals(0, result.failedCount());
    assertEquals(0, result.sentCount());

    verify(jobExecutionRepository).save(any(JobExecutionRecord.class));
  }
}
