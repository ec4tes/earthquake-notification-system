package com.ec4tes.earthquake.job.service;

import com.ec4tes.earthquake.client.telegram.TelegramApiClient;
import com.ec4tes.earthquake.client.telegram.exception.TelegramClientException;
import com.ec4tes.earthquake.config.EarthquakeFilterProperties;
import com.ec4tes.earthquake.earthquake.domain.Earthquake;
import com.ec4tes.earthquake.earthquake.service.EarthquakeProvider;
import com.ec4tes.earthquake.job.domain.EarthquakeCheckResult;
import com.ec4tes.earthquake.job.exception.EarthquakeCheckAlreadyRunningException;
import com.ec4tes.earthquake.notification.domain.NotificationCandidate;
import com.ec4tes.earthquake.notification.domain.NotificationDecisionResult;
import com.ec4tes.earthquake.notification.formatter.EarthquakeMessageFormatter;
import com.ec4tes.earthquake.notification.service.NotificationDecisionEngine;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class EarthquakeCheckService {

  private static final Logger log = LoggerFactory.getLogger(EarthquakeCheckService.class);

  private final EarthquakeProvider earthquakeProvider;
  private final NotificationDecisionEngine notificationDecisionEngine;
  private final EarthquakeMessageFormatter messageFormatter;
  private final TelegramApiClient telegramApiClient;
  private final EarthquakeFilterProperties filterProperties;
  private final AtomicBoolean running = new AtomicBoolean(false);

  public EarthquakeCheckService(
      EarthquakeProvider earthquakeProvider,
      NotificationDecisionEngine notificationDecisionEngine,
      EarthquakeMessageFormatter messageFormatter,
      TelegramApiClient telegramApiClient,
      EarthquakeFilterProperties filterProperties) {
    this.earthquakeProvider = earthquakeProvider;
    this.notificationDecisionEngine = notificationDecisionEngine;
    this.messageFormatter = messageFormatter;
    this.telegramApiClient = telegramApiClient;
    this.filterProperties = filterProperties;
  }

  public EarthquakeCheckResult runCheck() {

    if (!running.compareAndSet(false, true)) {
      throw new EarthquakeCheckAlreadyRunningException();
    }

    try {

      String jobId = UUID.randomUUID().toString();

      Instant endTime = Instant.now();
      Instant startTime = endTime.minus(filterProperties.maxEventAgeMinutes(), ChronoUnit.MINUTES);

      log.info(
          "Earthquake check started. jobId={}, startTime={}, endTime={}",
          jobId,
          startTime,
          endTime);

      List<Earthquake> earthquakes = earthquakeProvider.findEarthquakes(startTime, endTime);

      NotificationDecisionResult decisionResult = notificationDecisionEngine.evaluate(earthquakes);

      int sentCount = 0;
      int failedCount = 0;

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

      EarthquakeCheckResult result =
          new EarthquakeCheckResult(
              jobId, earthquakes.size(), decisionResult.acceptedCount(), sentCount, failedCount);

      log.info(
          "Earthquake check completed. jobId={}, found={}, eligible={}, sent={}, failed={}",
          jobId,
          result.foundCount(),
          result.eligibleCount(),
          result.sentCount(),
          result.failedCount());

      return result;

    } finally {
      running.set(false);
    }
  }
}
