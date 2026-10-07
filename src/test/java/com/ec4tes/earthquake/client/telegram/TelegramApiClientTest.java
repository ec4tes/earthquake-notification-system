package com.ec4tes.earthquake.client.telegram;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ec4tes.earthquake.client.telegram.exception.TelegramApiException;
import com.ec4tes.earthquake.client.telegram.exception.TelegramHttpException;
import com.ec4tes.earthquake.client.telegram.exception.TelegramTimeoutException;
import com.ec4tes.earthquake.config.HttpProperties;
import com.ec4tes.earthquake.config.TelegramProperties;
import com.ec4tes.earthquake.config.TelegramWebClientConfig;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

class TelegramApiClientTest {

  private HttpServer server;

  @AfterEach
  void tearDown() {
    if (server != null) {
      server.stop(0);
    }
  }

  @Test
  void shouldSendMessageSuccessfully() throws IOException {

    AtomicReference<String> requestPath = new AtomicReference<>();
    AtomicReference<String> requestBody = new AtomicReference<>();

    startServer(
        exchange -> {
          requestPath.set(exchange.getRequestURI().getPath());

          requestBody.set(
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));

          respond(exchange, 200, "{\"ok\":true}");
        });

    TelegramApiClient client = createClient();

    client.sendMessage("Deprem <Malatya> & çevresi").block(Duration.ofSeconds(5));

    assertEquals("/bottest-token/sendMessage", requestPath.get());

    assertTrue(requestBody.get().contains("\"chat_id\":\"test-chat-id\""));

    assertTrue(requestBody.get().contains("&lt;Malatya&gt;"));

    assertTrue(requestBody.get().contains("&amp;"));

    assertTrue(requestBody.get().contains("\"parse_mode\":\"HTML\""));
  }

  @Test
  void shouldThrowTelegramApiExceptionWhenTelegramReturnsOkFalse() throws IOException {

    startServer(
        exchange ->
            respond(
                exchange,
                200,
                """
                {
                    "ok": false,
                    "error_code": 400,
                    "description": "Bad Request"
                }
                """));

    TelegramApiClient client = createClient();

    assertThrows(
        TelegramApiException.class,
        () -> client.sendMessage("test message").block(Duration.ofSeconds(5)));
  }

  @Test
  void shouldThrowTelegramHttpExceptionWhenTelegramReturns400() throws IOException {

    startServer(
        exchange ->
            respond(
                exchange,
                400,
                """
              {
                "ok": false,
                "error_code": 400,
                "description": "Bad Request"
              }
              """));

    TelegramApiClient client = createClient();

    TelegramHttpException exception =
        assertThrows(
            TelegramHttpException.class,
            () -> client.sendMessage("test message").block(Duration.ofSeconds(5)));

    assertEquals(400, exception.getStatusCode());
  }

  @Test
  void shouldThrowTelegramHttpExceptionWhenTelegramReturns500() throws IOException {

    startServer(
        exchange ->
            respond(
                exchange,
                500,
                """
              {
                "ok": false,
                "error_code": 500,
                "description": "Internal Server Error"
              }
              """));

    TelegramApiClient client = createClient();

    TelegramHttpException exception =
        assertThrows(
            TelegramHttpException.class,
            () -> client.sendMessage("test message").block(Duration.ofSeconds(5)));

    assertEquals(500, exception.getStatusCode());
  }

  @Test
  void shouldThrowTelegramTimeoutExceptionWhenRequestTimesOut() throws IOException {

    startServer(
        exchange -> {
          try {
            Thread.sleep(1500);

            respond(
                exchange,
                200,
                """
              {
                "ok": true
              }
              """);
          } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
          } catch (IOException ignored) {
            // Client may close the connection after timing out.
          }
        });

    TelegramApiClient client = createClient();

    assertThrows(
        TelegramTimeoutException.class,
        () -> client.sendMessage("test message").block(Duration.ofSeconds(5)));
  }

  @Test
  void shouldNotExposeTokenInExceptionMessage() throws IOException {

    startServer(
        exchange ->
            respond(
                exchange,
                500,
                """
              {
                "ok": false,
                "error_code": 500,
                "description": "Internal Server Error"
              }
              """));

    TelegramApiClient client = createClient();

    TelegramHttpException exception =
        assertThrows(
            TelegramHttpException.class,
            () -> client.sendMessage("test message").block(Duration.ofSeconds(5)));

    assertFalse(exception.getMessage().contains("test-token"));
  }

  @Test
  void shouldUseConfiguredChatId() throws IOException {

    AtomicReference<String> requestBody = new AtomicReference<>();

    startServer(
        exchange -> {
          requestBody.set(
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));

          respond(exchange, 200, "{\"ok\":true}");
        });

    TelegramApiClient client = createClient();

    client.sendMessage("test message").block(Duration.ofSeconds(5));

    assertTrue(requestBody.get().contains("\"chat_id\":\"test-chat-id\""));
  }

  private void startServer(HttpHandler handler) throws IOException {

    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

    server.createContext("/", handler);
    server.start();
  }

  private TelegramApiClient createClient() {

    HttpProperties httpProperties =
        new HttpProperties(Duration.ofMillis(300), Duration.ofMillis(300));

    TelegramProperties telegramProperties = new TelegramProperties("test-token", "test-chat-id");

    String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

    WebClient webClient =
        new TelegramWebClientConfig()
            .telegramWebClient(WebClient.builder(), httpProperties, baseUrl);

    return new TelegramApiClient(webClient, telegramProperties, new TelegramHtmlEscaper());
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
