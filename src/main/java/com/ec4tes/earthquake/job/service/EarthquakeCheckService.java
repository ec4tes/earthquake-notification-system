package com.ec4tes.earthquake.job.service;

import com.ec4tes.earthquake.client.telegram.TelegramApiClient;
import com.ec4tes.earthquake.common.exception.FailureCategory;
import com.ec4tes.earthquake.config.EarthquakeFilterProperties;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.service.EarthquakeProvider;
import com.ec4tes.earthquake.job.domain.EarthquakeCheckResult;
import com.ec4tes.earthquake.job.exception.EarthquakeCheckAlreadyRunningException;
import com.ec4tes.earthquake.job.repository.JobExecutionRecord;
import com.ec4tes.earthquake.job.repository.JobExecutionRepository;
import com.ec4tes.earthquake.job.repository.JobExecutionStatus;
import com.ec4tes.earthquake.job.repository.JobExecutionTrigger;
import com.ec4tes.earthquake.monitoring.JobTelemetry;
import com.ec4tes.earthquake.notification.domain.NotificationCandidate;
import com.ec4tes.earthquake.notification.domain.NotificationDecisionResult;
import com.ec4tes.earthquake.notification.formatter.EarthquakeMessageFormatter;
import com.ec4tes.earthquake.notification.repository.ClaimResult;
import com.ec4tes.earthquake.notification.repository.NotificationClaimPolicy;
import com.ec4tes.earthquake.notification.repository.NotificationDeliveryOutcome;
import com.ec4tes.earthquake.notification.repository.NotificationRecord;
import com.ec4tes.earthquake.notification.repository.NotificationRepository;
import com.ec4tes.earthquake.notification.repository.NotificationStatus;
import com.ec4tes.earthquake.notification.service.EarthquakeDocumentIdGenerator;
import com.ec4tes.earthquake.notification.service.NotificationDecisionEngine;
import com.ec4tes.earthquake.persistence.exception.FirestorePersistenceException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class EarthquakeCheckService {

  private static final Logger log = LoggerFactory.getLogger(EarthquakeCheckService.class);

  private static final Duration JOB_RETENTION = Duration.ofDays(7);

  private static final Duration NOTIFICATION_RETENTION = Duration.ofDays(30);

  private static final NotificationClaimPolicy CLAIM_POLICY =
      new NotificationClaimPolicy(Duration.ofMinutes(2), Duration.ofMinutes(1), 3);

  private final EarthquakeProvider earthquakeProvider;
  private final NotificationDecisionEngine notificationDecisionEngine;
  private final EarthquakeMessageFormatter messageFormatter;
  private final TelegramApiClient telegramApiClient;
  private final EarthquakeFilterProperties filterProperties;
  private final JobExecutionRepository jobExecutionRepository;
  private final NotificationRepository notificationRepository;
  private final EarthquakeDocumentIdGenerator documentIdGenerator;

  private final AtomicBoolean running = new AtomicBoolean(false);
  private JobTelemetry telemetry;

  @Autowired
  public void setTelemetry(JobTelemetry telemetry) {
    this.telemetry = telemetry;
  }

  @Autowired
  public EarthquakeCheckService(
      EarthquakeProvider earthquakeProvider,
      NotificationDecisionEngine notificationDecisionEngine,
      EarthquakeMessageFormatter messageFormatter,
      TelegramApiClient telegramApiClient,
      EarthquakeFilterProperties filterProperties,
      JobExecutionRepository jobExecutionRepository,
      org.springframework.beans.factory.ObjectProvider<NotificationRepository>
          notificationRepositoryProvider,
      EarthquakeDocumentIdGenerator documentIdGenerator) {

    this.earthquakeProvider = earthquakeProvider;
    this.notificationDecisionEngine = notificationDecisionEngine;
    this.messageFormatter = messageFormatter;
    this.telegramApiClient = telegramApiClient;
    this.filterProperties = filterProperties;
    this.jobExecutionRepository = jobExecutionRepository;
    this.notificationRepository = notificationRepositoryProvider.getIfAvailable();
    this.documentIdGenerator = documentIdGenerator;
  }

  // Compatibility constructor for existing unit tests.
  // It intentionally does not enable unprotected sending.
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
    this.notificationRepository = null;
    this.documentIdGenerator = new EarthquakeDocumentIdGenerator();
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
    String previousJobId = MDC.get("jobId");
    MDC.put("jobId", jobId);
    long startedNanos = System.nanoTime();
    Instant startedAt = Instant.now();

    int foundCount = 0;
    int eligibleCount = 0;
    int sentCount = 0;
    int failedCount = 0;
    int skippedCount = 0;

    JobExecutionStatus status = JobExecutionStatus.FAILED;
    String errorCode = null;

    try {
      Instant endTime = Instant.now();

      Instant startTime = endTime.minus(filterProperties.maxEventAgeMinutes(), ChronoUnit.MINUTES);

      log.atInfo()
          .addKeyValue("event", "job_started")
          .addKeyValue("trigger", trigger.name())
          .addKeyValue("startTime", startTime.toString())
          .addKeyValue("endTime", endTime.toString())
          .log("Earthquake check started");

      List<Earthquake> earthquakes = earthquakeProvider.findEarthquakes(startTime, endTime);

      foundCount = earthquakes.size();

      NotificationDecisionResult decisionResult = notificationDecisionEngine.evaluate(earthquakes);

      eligibleCount = decisionResult.acceptedCount();

      // Never send messages without atomic deduplication.
      if (notificationRepository == null && !decisionResult.candidates().isEmpty()) {

        throw new IllegalStateException(
            "Notification repository is unavailable; " + "Telegram sending is disabled");
      }

      for (NotificationCandidate candidate : decisionResult.candidates()) {

        Earthquake earthquake = candidate.earthquake();

        String documentId = documentIdGenerator.generate(earthquake);

        String claimToken = UUID.randomUUID().toString();

        Instant now = Instant.now();

        // Prepare the message before acquiring a claim.
        String message = messageFormatter.format(candidate);

        NotificationRecord record =
            new NotificationRecord(
                documentId,
                "AFAD",
                earthquake.sourceEventId(),
                earthquake.occurredAt(),
                earthquake.magnitude(),
                NotificationStatus.PENDING,
                now,
                null,
                now.plus(NOTIFICATION_RETENTION),
                1,
                now.plus(CLAIM_POLICY.leaseDuration()),
                claimToken,
                NotificationDeliveryOutcome.NOT_ATTEMPTED,
                null);

        // Firestore failures must abort processing.
        // Never bypass claim protection.
        ClaimResult claimResult = notificationRepository.claim(record, CLAIM_POLICY, now);

        if (!claimResult.acquired()) {
          skippedCount++;

          log.atInfo()
              .addKeyValue("event", "notification_skipped")
              .addKeyValue("documentId", documentId)
              .addKeyValue("reason", claimResult.status().name())
              .log("Notification skipped");

          continue;
        }
        notificationRepository.markAsSending(documentId, claimToken);

        try {
          telegramApiClient.sendMessage(message).block();

        } catch (RuntimeException exception) {
          // A failed request may still have reached Telegram.
          // UNKNOWN must not be retried automatically.
          notificationRepository.markAsFailed(
              documentId, claimToken, NotificationDeliveryOutcome.UNKNOWN, null);

          failedCount++;

          log.atWarn()
              .addKeyValue("event", "delivery_unknown")
              .addKeyValue("documentId", documentId)
              .addKeyValue("errorCategory", FailureCategory.classify(exception).name())
              .log("Telegram delivery requires operator review; no automatic resend");

          continue;
        }

        // Only mark SENT after Telegram confirms success.
        // Persistence errors propagate instead of being ignored.
        notificationRepository.markAsSent(documentId, claimToken, Instant.now());

        sentCount++;

        log.atInfo()
            .addKeyValue("event", "notification_sent")
            .addKeyValue("documentId", documentId)
            .log("Telegram notification sent");
      }

      status = failedCount > 0 ? JobExecutionStatus.PARTIAL : JobExecutionStatus.SUCCESS;

      if (failedCount > 0) {
        errorCode = "TELEGRAM_SEND_FAILED";
      }

      EarthquakeCheckResult result =
          new EarthquakeCheckResult(
              jobId, status, foundCount, eligibleCount, sentCount, skippedCount, failedCount);

      return result;

    } catch (RuntimeException exception) {

      status = JobExecutionStatus.FAILED;
      errorCode = FailureCategory.classify(exception).name();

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
              skippedCount,
              failedCount,
              errorCode,
              finishedAt.plus(JOB_RETENTION));

      try {
        try {
          jobExecutionRepository.save(executionRecord);
        } catch (RuntimeException persistenceError) {
          log.atError()
              .addKeyValue("event", "job_persistence_failed")
              .addKeyValue("errorCategory", "PERSISTENCE")
              .log("Job execution could not be saved");
          // Preserve the original failure; otherwise fail the request instead of reporting success.
          if (status != JobExecutionStatus.FAILED) {
            status = JobExecutionStatus.FAILED;
            errorCode = "PERSISTENCE";
            throw new FirestorePersistenceException(
                "Job execution could not be saved", persistenceError);
          }
        }
      } finally {
        try {
          long elapsedNanos = System.nanoTime() - startedNanos;
          String outcome =
              status == JobExecutionStatus.SUCCESS
                  ? (eligibleCount == 0 ? "NO_CANDIDATES" : "SUCCESS")
                  : status.name();
          var event =
              status == JobExecutionStatus.FAILED
                  ? log.atError()
                  : status == JobExecutionStatus.PARTIAL ? log.atWarn() : log.atInfo();
          event
              .addKeyValue("event", "job_finished")
              .addKeyValue("outcome", outcome)
              .addKeyValue("durationMs", elapsedNanos / 1_000_000)
              .addKeyValue("found", foundCount)
              .addKeyValue("eligible", eligibleCount)
              .addKeyValue("sent", sentCount)
              .addKeyValue("skipped", skippedCount)
              .addKeyValue("failed", failedCount)
              .addKeyValue("errorCode", errorCode)
              .log("Earthquake check finished");
          if (telemetry != null) telemetry.record(outcome, elapsedNanos, sentCount, failedCount);
        } finally {
          if (previousJobId == null) MDC.remove("jobId");
          else MDC.put("jobId", previousJobId);
          running.set(false);
        }
      }
    }
  }
}
