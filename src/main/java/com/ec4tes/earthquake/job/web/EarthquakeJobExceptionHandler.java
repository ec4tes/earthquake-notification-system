package com.ec4tes.earthquake.job.web;

import com.ec4tes.earthquake.client.afad.exception.AfadClientException;
import com.ec4tes.earthquake.job.exception.EarthquakeCheckAlreadyRunningException;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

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

    JobErrorResponse response =
        new JobErrorResponse(
            "AFAD_SERVICE_ERROR", "Earthquake data could not be retrieved", Instant.now());

    return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(response);
  }
}
