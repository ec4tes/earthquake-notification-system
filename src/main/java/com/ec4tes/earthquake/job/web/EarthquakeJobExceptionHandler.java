package com.ec4tes.earthquake.job.web;

import com.ec4tes.earthquake.client.afad.exception.AfadClientException;
import com.ec4tes.earthquake.common.exception.FailureCategory;
import com.ec4tes.earthquake.job.exception.EarthquakeCheckAlreadyRunningException;
import com.ec4tes.earthquake.persistence.exception.FirestorePersistenceException;
import jakarta.validation.ConstraintViolationException;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class EarthquakeJobExceptionHandler {

  @ExceptionHandler(EarthquakeCheckAlreadyRunningException.class)
  public ResponseEntity<JobErrorResponse> handleAlreadyRunning(
      EarthquakeCheckAlreadyRunningException exception) {

    JobErrorResponse response =
        new JobErrorResponse(
            "EARTHQUAKE_CHECK_ALREADY_RUNNING",
            "An earthquake check is already running",
            Instant.now());

    return ResponseEntity.status(HttpStatus.CONFLICT).body(response);
  }

  @ExceptionHandler(AfadClientException.class)
  public ResponseEntity<JobErrorResponse> handleAfadError(AfadClientException exception) {

    FailureCategory category = FailureCategory.classify(exception);
    if (category == FailureCategory.RATE_LIMIT) {
      return ResponseEntity.status(503)
          .header("Retry-After", "60")
          .body(
              new JobErrorResponse(
                  "UPSTREAM_RATE_LIMIT", "Data provider rate limit reached", Instant.now()));
    }
    if (category == FailureCategory.TIMEOUT) {
      return safe(504, "UPSTREAM_TIMEOUT", "Data provider timed out");
    }

    JobErrorResponse response =
        new JobErrorResponse(
            "AFAD_SERVICE_ERROR", "Earthquake data could not be retrieved", Instant.now());

    return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(response);
  }

  @ExceptionHandler(FirestorePersistenceException.class)
  public ResponseEntity<JobErrorResponse> persistence(FirestorePersistenceException exception) {
    return safe(503, "PERSISTENCE_ERROR", "Storage operation could not be completed");
  }

  @ExceptionHandler({
    MethodArgumentNotValidException.class,
    MethodArgumentTypeMismatchException.class,
    ConstraintViolationException.class,
    HttpMessageNotReadableException.class
  })
  public ResponseEntity<JobErrorResponse> validation(Exception exception) {
    return safe(400, "VALIDATION_ERROR", "Invalid request");
  }

  @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
  public ResponseEntity<JobErrorResponse> method(HttpRequestMethodNotSupportedException exception) {
    return safe(405, "METHOD_NOT_ALLOWED", "HTTP method is not supported");
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<JobErrorResponse> unexpected(Exception exception) {
    return safe(500, "INTERNAL_ERROR", "Request could not be completed");
  }

  private ResponseEntity<JobErrorResponse> safe(int status, String code, String message) {
    return ResponseEntity.status(status).body(new JobErrorResponse(code, message, Instant.now()));
  }
}
