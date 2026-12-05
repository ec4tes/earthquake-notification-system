package com.ec4tes.earthquake.monitoring;

import java.util.Arrays;
import java.util.List;
import org.springframework.boot.json.JsonWriter;
import org.springframework.boot.logging.structured.StructuredLoggingJsonMembersCustomizer;

/**
 * Logging initializes before application beans. Cloud Run supplies secrets as environment values.
 */
public class SecretRedactingJsonCustomizer
    implements StructuredLoggingJsonMembersCustomizer<Object> {
  private final List<String> secrets;

  public SecretRedactingJsonCustomizer() {
    this(System.getenv("TELEGRAM_BOT_TOKEN"), System.getenv("TELEGRAM_CHAT_ID"));
  }

  SecretRedactingJsonCustomizer(String... secrets) {
    this.secrets = Arrays.stream(secrets).filter(s -> s != null && !s.isBlank()).toList();
  }

  @Override
  public void customize(JsonWriter.Members<Object> members) {
    members.applyingValueProcessor(JsonWriter.ValueProcessor.of(String.class, this::redact));
  }

  String redact(String value) {
    String result = value;
    for (String secret : secrets) result = result.replace(secret, "[REDACTED]");
    return result
        .replaceAll("(?i)Bearer\\s+[^\\s\\\"]+", "Bearer [REDACTED]")
        .replaceAll("/bot[^/\\s]+/", "/bot[REDACTED]/");
  }
}
