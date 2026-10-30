package com.ec4tes.earthquake.job.service;

import com.ec4tes.earthquake.client.telegram.TelegramApiClient;
import com.ec4tes.earthquake.client.telegram.exception.TelegramClientException;
import com.ec4tes.earthquake.config.EarthquakeFilterProperties;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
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
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class EarthquakeCheckService {

  private static final Logger log = LoggerFactory.getLogger(EarthquakeCheckService.class);

  private static final Duration JOB_RETENTION = Duration.ofDays(7);

  private final EarthquakeProvider earthquakeProvider;
  private final NotificationDecisionEngine notificationDecisionEngine;
  private final EarthquakeMessageFormatter messageFormatter;
  private final TelegramApiClient telegramApiClient;
  private final EarthquakeFilterProperties filterProperties;
  private final JobExecutionRepository jobExecutionRepository;

  private final AtomicBoolean running = new AtomicBoolean(false);

  public EarthquakeCheckService(
      EarthquakeProvider earthquakeProvider,
      NotificationDecisionEngine notificationDecisionEngine,
      EarthquakeMessageFormatter messageFormatter,
      TelegramApiClient telegramApiClient,
      EarthquakeFilterProperties filterProperties,
      JobExecutionRepository jobExecutionRepository) {

    this.earthquakeProvider = earthquakeProvider;
    this.notificationDecisionEngine = notificationDecisionEngine;
    this.messageFormatter = messageFormatter;
    this.telegramApiClient = telegramApiClient;
    this.filterProperties = filterProperties;
    this.jobExecutionRepository = jobExecutionRepository;
  }

  public EarthquakeCheckResult runCheck() {
    return runCheck(JobExecutionTrigger.MANUAL);
  }

  public EarthquakeCheckResult runCheck(JobExecutionTrigger trigger) {

    Objects.requireNonNull(trigger, "Job trigger must not be null");

    if (!running.compareAndSet(false, true)) {
      throw new EarthquakeCheckAlreadyRunningException();
    }

    String jobId = UUID.randomUUID().toString();
    Instant startedAt = Instant.now();

    int foundCount = 0;
    int eligibleCount = 0;
    int sentCount = 0;
    int failedCount = 0;

    JobExecutionStatus status = JobExecutionStatus.FAILED;
    String errorCode = null;

    try {

      Instant endTime = Instant.now();
      Instant startTime = endTime.minus(filterProperties.maxEventAgeMinutes(), ChronoUnit.MINUTES);

      log.info(
          "Earthquake check started. jobId={}, trigger={}, startTime={}, endTime={}",
          jobId,
          trigger,
          startTime,
          endTime);

      List<Earthquake> earthquakes = earthquakeProvider.findEarthquakes(startTime, endTime);

      foundCount = earthquakes.size();

      NotificationDecisionResult decisionResult = notificationDecisionEngine.evaluate(earthquakes);

      eligibleCount = decisionResult.acceptedCount();

      for (NotificationCandidate candidate : decisionResult.candidates()) {

        String message = messageFormatter.format(candidate);

        try {
          telegramApiClient.sendMessage(message).block();
          sentCount++;

        } catch (TelegramClientException exception) {
          failedCount++;

          log.warn(
              "Telegram message failed. jobId={}, eventId={}",
              jobId,
              candidate.earthquake().sourceEventId());
        }
      }

      status = failedCount > 0 ? JobExecutionStatus.PARTIAL : JobExecutionStatus.SUCCESS;

      if (failedCount > 0) {
        errorCode = "TELEGRAM_SEND_FAILED";
      }

      EarthquakeCheckResult result =
          new EarthquakeCheckResult(jobId, foundCount, eligibleCount, sentCount, failedCount);

      log.info(
          "Earthquake check completed. jobId={}, found={}, eligible={}, sent={}, failed={}",
          jobId,
          result.foundCount(),
          result.eligibleCount(),
          result.sentCount(),
          result.failedCount());

      return result;

    } catch (RuntimeException exception) {

      status = JobExecutionStatus.FAILED;
      errorCode = "EARTHQUAKE_CHECK_FAILED";

      log.error("Earthquake check failed. jobId={}", jobId, exception);

      throw exception;

    } finally {

      Instant finishedAt = Instant.now();

      JobExecutionRecord executionRecord =
          new JobExecutionRecord(
              jobId,
              startedAt,
              finishedAt,
              trigger,
              status,
              foundCount,
              eligibleCount,
              sentCount,
              0,
              failedCount,
              errorCode,
              finishedAt.plus(JOB_RETENTION));

      try {
        saveExecutionSafely(executionRecord);
      } finally {
        running.set(false);
      }
    }
  }

  private void saveExecutionSafely(JobExecutionRecord record) {

    try {
      jobExecutionRepository.save(record);

    } catch (RuntimeException exception) {
      log.warn("Failed to save job execution. jobId={}", record.jobId(), exception);
    }
  }
}
