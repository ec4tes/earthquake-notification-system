package com.ec4tes.earthquake.client.afad;

import static org.junit.jupiter.api.Assertions.*;

import com.ec4tes.earthquake.client.afad.exception.AfadConnectionException;
import com.ec4tes.earthquake.client.afad.exception.AfadHttpException;
import com.ec4tes.earthquake.client.afad.exception.AfadParseException;
import com.ec4tes.earthquake.client.afad.exception.AfadTimeoutException;
import com.ec4tes.earthquake.config.AfadProperties;
import com.ec4tes.earthquake.config.AfadWebClientConfig;
import com.ec4tes.earthquake.config.HttpProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.reactive.function.client.WebClient;
import tools.jackson.databind.JsonNode;

class AfadApiClientTest {

  private static final String EVENTS_PATH = "/apiv2/event/filter";

  @Test
  void retriesTransientErrorsAtMostTwice() throws IOException {
    var requests = new java.util.concurrent.atomic.AtomicInteger();
    startServer(
        exchange -> {
          int attempt = requests.incrementAndGet();
          respond(exchange, attempt < 3 ? 503 : 200, attempt < 3 ? "{}" : "[]");
        });
    assertTrue(
        createClient()
            .fetchEvents(new LinkedMultiValueMap<>())
            .block(Duration.ofSeconds(5))
            .isArray());
    assertEquals(3, requests.get());
  }

  @Test
  void stopsAfterRetryBudgetAndPreservesOriginalError() throws IOException {
    var requests = new java.util.concurrent.atomic.AtomicInteger();
    startServer(
        exchange -> {
          requests.incrementAndGet();
          respond(exchange, 503, "{}");
        });
    assertThrows(
        AfadHttpException.class,
        () -> createClient().fetchEvents(new LinkedMultiValueMap<>()).block(Duration.ofSeconds(5)));
    assertEquals(3, requests.get());
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(ints = {400, 401, 403, 404, 429})
  void neverImmediatelyRetriesPermanentErrorsOrRateLimits(int status) throws IOException {
    var requests = new java.util.concurrent.atomic.AtomicInteger();
    startServer(
        exchange -> {
          requests.incrementAndGet();
          respond(exchange, status, "{}");
        });
    assertThrows(
        AfadHttpException.class,
        () -> createClient().fetchEvents(new LinkedMultiValueMap<>()).block());
    assertEquals(1, requests.get());
  }

  private HttpServer server;

  @AfterEach
  void tearDown() {
    if (server != null) {
      server.stop(0);
    }
  }

  @Test
  void shouldFetchEventsSuccessfully() throws IOException {

    AtomicReference<String> requestPath = new AtomicReference<>();
    AtomicReference<String> requestQuery = new AtomicReference<>();
    AtomicReference<String> acceptHeader = new AtomicReference<>();
    AtomicReference<String> userAgentHeader = new AtomicReference<>();

    String response = readFixture("success-response.json");

    startServer(
        exchange -> {
          requestPath.set(exchange.getRequestURI().getPath());
          requestQuery.set(exchange.getRequestURI().getRawQuery());
          acceptHeader.set(exchange.getRequestHeaders().getFirst("Accept"));
          userAgentHeader.set(exchange.getRequestHeaders().getFirst("User-Agent"));

          respond(exchange, 200, response);
        });

    LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
    params.add("start", "2026-09-23T00:00:00");

    JsonNode result = createClient().fetchEvents(params).block(Duration.ofSeconds(5));

    assertNotNull(result);
    assertEquals(EVENTS_PATH, requestPath.get());
    assertTrue(requestQuery.get().contains("start="));
    assertEquals("application/json", acceptHeader.get());
    assertEquals("earthquake-notification-system/1.0", userAgentHeader.get());
  }

  @Test
  void shouldConvertHttp400ToAfadHttpException() throws IOException {

    startServer(exchange -> respond(exchange, 400, "invalid request"));

    AfadHttpException exception =
        assertThrows(
            AfadHttpException.class,
            () -> createClient().fetchEvents(new LinkedMultiValueMap<>()).block());

    assertEquals(400, exception.getStatusCode());
  }

  @Test
  void shouldConvertHttp500ToAfadHttpException() throws IOException {

    startServer(exchange -> respond(exchange, 500, "private-response-text"));

    AfadHttpException exception =
        assertThrows(
            AfadHttpException.class,
            () -> createClient().fetchEvents(new LinkedMultiValueMap<>()).block());

    assertEquals(500, exception.getStatusCode());
    assertFalse(exception.getMessage().contains("private-response-text"));
  }

  @Test
  void shouldConvertInvalidJsonToAfadParseException() throws IOException {

    startServer(exchange -> respond(exchange, 200, "{\"eventId\":"));

    assertThrows(
        AfadParseException.class,
        () -> createClient().fetchEvents(new LinkedMultiValueMap<>()).block());
  }

  @Test
  void shouldConvertEmptyResponseToAfadParseException() throws IOException {

    startServer(
        exchange -> {
          exchange.sendResponseHeaders(204, -1);
          exchange.close();
        });

    assertThrows(
        AfadParseException.class,
        () -> createClient().fetchEvents(new LinkedMultiValueMap<>()).block());
  }

  @Test
  void shouldConvertTimeoutToAfadTimeoutException() throws IOException {

    startServer(
        exchange -> {
          try {
            Thread.sleep(1500);
            respond(exchange, 200, "[]");
          } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
          } catch (IOException ignored) {
            // Client may close the connection after timing out.
          }
        });

    assertThrows(
        AfadTimeoutException.class,
        () -> createClient().fetchEvents(new LinkedMultiValueMap<>()).block(Duration.ofSeconds(5)));
  }

  @Test
  void shouldConvertConnectionFailureToAfadConnectionException() throws IOException {

    int port;

    try (ServerSocket socket = new ServerSocket(0)) {
      port = socket.getLocalPort();
    }

    AfadApiClient client = createClient(port, Duration.ofMillis(300), Duration.ofMillis(300));

    assertThrows(
        AfadConnectionException.class,
        () -> client.fetchEvents(new LinkedMultiValueMap<>()).block(Duration.ofSeconds(5)));
  }

  private void startServer(HttpHandler handler) throws IOException {

    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(EVENTS_PATH, handler);
    server.start();
  }

  private AfadApiClient createClient() {
    return createClient(
        server.getAddress().getPort(), Duration.ofMillis(300), Duration.ofMillis(300));
  }

  private AfadApiClient createClient(int port, Duration connectionTimeout, Duration readTimeout) {

    HttpProperties properties = new HttpProperties(connectionTimeout, readTimeout);

    AfadProperties afadProperties = new AfadProperties(URI.create("http://127.0.0.1:" + port));

    WebClient webClient =
        new AfadWebClientConfig().afadWebClient(WebClient.builder(), afadProperties, properties);

    return new AfadApiClient(webClient, properties);
  }

  private String readFixture(String name) throws IOException {

    try (InputStream input =
        getClass().getClassLoader().getResourceAsStream("fixtures/afad/" + name)) {

      assertNotNull(input, "Fixture not found: " + name);

      return new String(input.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private void respond(HttpExchange exchange, int status, String body) throws IOException {

    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);

    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);

    try (OutputStream output = exchange.getResponseBody()) {
      output.write(bytes);
    }
  }
}
