package com.ec4tes.earthquake.job;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.ec4tes.earthquake.client.afad.*;
import com.ec4tes.earthquake.client.afad.mapper.AfadEarthquakeMapper;
import com.ec4tes.earthquake.client.telegram.*;
import com.ec4tes.earthquake.config.*;
import com.ec4tes.earthquake.earthquake.filter.*;
import com.ec4tes.earthquake.earthquake.service.HaversineDistanceCalculator;
import com.ec4tes.earthquake.job.service.EarthquakeCheckService;
import com.ec4tes.earthquake.job.web.*;
import com.ec4tes.earthquake.notification.formatter.EarthquakeMessageFormatter;
import com.ec4tes.earthquake.notification.repository.NotificationRepository;
import com.ec4tes.earthquake.notification.service.*;
import com.ec4tes.earthquake.persistence.firestore.*;
import com.ec4tes.earthquake.persistence.firestore.config.FirestoreProperties;
import com.google.cloud.firestore.*;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.reactive.function.client.WebClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * Real controller -> AFAD HTTP -> filters -> Firestore transaction -> Telegram HTTP -> job record.
 */
@EnabledIfEnvironmentVariable(named = "FIRESTORE_EMULATOR_HOST", matches = "127\\.0\\.0\\.1:8080")
class OrchestrationIntegrationTest {
  private Firestore firestore;
  private HttpServer server;
  private MockMvc mvc;
  private String eventId;
  private final List<String> jobs = new ArrayList<>();
  private final AtomicInteger sends = new AtomicInteger();
  private int telegramStatus = 200;

  @BeforeEach
  void setup() throws Exception {
    firestore =
        FirestoreOptions.newBuilder()
            .setProjectId("demo-earthquake-notification")
            .setEmulatorHost("127.0.0.1:8080")
            .build()
            .getService();
    eventId = "integration-" + UUID.randomUUID();
    Instant now = Instant.now().minusSeconds(5);
    String date = LocalDateTime.ofInstant(now, ZoneOffset.UTC).toString();
    String fixture =
        """
        [{"eventID":"%s","date":"%s","latitude":"38.35","longitude":"38.31",
          "depth":"7","magnitude":"4.6","type":"ML","location":"LOCAL TEST"}]
        """
            .formatted(eventId, date);
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/apiv2/event/filter",
        exchange -> {
          byte[] body = fixture.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, body.length);
          try (var out = exchange.getResponseBody()) {
            out.write(body);
          }
        });
    server.createContext(
        "/botlocal-test-token/sendMessage",
        exchange -> {
          sends.incrementAndGet();
          byte[] body =
              (telegramStatus == 200 ? "{\"ok\":true}" : "{\"ok\":false}")
                  .getBytes(StandardCharsets.UTF_8);
          exchange.getRequestBody().readAllBytes();
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(telegramStatus, body.length);
          try (var out = exchange.getResponseBody()) {
            out.write(body);
          }
        });
    server.start();
    String base = "http://127.0.0.1:" + server.getAddress().getPort();
    var http = new HttpProperties(Duration.ofSeconds(1), Duration.ofSeconds(2));
    var afad =
        new AfadApiClient(
            new AfadWebClientConfig()
                .afadWebClient(WebClient.builder(), new AfadProperties(URI.create(base)), http),
            http);
    var provider =
        new AfadEarthquakeProvider(afad, new AfadEarthquakeMapper(), JsonMapper.builder().build());
    var filter = new EarthquakeFilterProperties(38.35, 38.31, 4.5, 150, 10);
    var pipeline =
        new EarthquakeFilterPipeline(
            List.of(
                new MinimumMagnitudeFilter(filter),
                new MaximumDistanceFilter(filter),
                new MaximumEventAgeFilter(filter, Clock.systemUTC())));
    var decision =
        new NotificationDecisionEngine(pipeline, new HaversineDistanceCalculator(), filter);
    var telegram =
        new TelegramApiClient(
            new TelegramWebClientConfig().telegramWebClient(WebClient.builder(), http, base),
            new TelegramProperties("local-test-token", "local-test-chat"));
    var persistence =
        new FirestoreProperties(true, "demo-earthquake-notification", Duration.ofSeconds(15));
    var beans = new StaticListableBeanFactory();
    beans.addBean("notifications", new FirestoreNotificationRepository(firestore, persistence));
    var service =
        new EarthquakeCheckService(
            provider,
            decision,
            new EarthquakeMessageFormatter(new TelegramHtmlEscaper()),
            telegram,
            filter,
            new FirestoreJobExecutionRepository(firestore, persistence),
            beans.getBeanProvider(NotificationRepository.class),
            new EarthquakeDocumentIdGenerator());
    mvc =
        MockMvcBuilders.standaloneSetup(new EarthquakeCheckController(service))
            .setControllerAdvice(new EarthquakeJobExceptionHandler())
            .build();
  }

  @Test
  void repeatedEndpointCallsSendOnceAndPersistBothExecutions() throws Exception {
    run("SUCCESS", 1, 0);
    run("SUCCESS", 0, 1);
    assertEquals(1, sends.get());
    assertEquals(
        "SENT",
        firestore
            .collection("notified_earthquakes")
            .document("afad-" + eventId)
            .get()
            .get(10, TimeUnit.SECONDS)
            .getString("status"));
    for (String job : jobs) {
      var record =
          firestore.collection("job_executions").document(job).get().get(10, TimeUnit.SECONDS);
      assertEquals("SCHEDULED", record.getString("trigger"));
      assertEquals("SUCCESS", record.getString("status"));
    }
  }

  @Test
  void ambiguousTelegramFailureIsNotSentAgainOnNextExecution() throws Exception {
    telegramStatus = 500;
    run("PARTIAL", 0, 0);
    telegramStatus = 200;
    run("SUCCESS", 0, 1);
    assertEquals(1, sends.get());
    assertEquals(
        "UNKNOWN",
        firestore
            .collection("notified_earthquakes")
            .document("afad-" + eventId)
            .get()
            .get(10, TimeUnit.SECONDS)
            .getString("deliveryOutcome"));
  }

  private void run(String status, int sent, int skipped) throws Exception {
    var response =
        mvc.perform(post("/internal/jobs/earthquake-check").header("X-CloudScheduler", "true"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value(status))
            .andExpect(jsonPath("$.sentCount").value(sent))
            .andExpect(jsonPath("$.skippedCount").value(skipped))
            .andReturn();
    jobs.add(
        JsonMapper.builder()
            .build()
            .readTree(response.getResponse().getContentAsString())
            .get("jobId")
            .asText());
  }

  @AfterEach
  void cleanup() throws Exception {
    if (server != null) server.stop(0);
    if (firestore != null) {
      try {
        firestore
            .collection("notified_earthquakes")
            .document("afad-" + eventId)
            .delete()
            .get(10, TimeUnit.SECONDS);
        for (String job : jobs)
          firestore.collection("job_executions").document(job).delete().get(10, TimeUnit.SECONDS);
      } finally {
        firestore.close();
      }
    }
  }
}
