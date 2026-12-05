package com.ec4tes.earthquake.job.web;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ec4tes.earthquake.client.afad.exception.AfadConnectionException;
import com.ec4tes.earthquake.job.domain.EarthquakeCheckResult;
import com.ec4tes.earthquake.job.exception.EarthquakeCheckAlreadyRunningException;
import com.ec4tes.earthquake.job.service.EarthquakeCheckService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(EarthquakeCheckController.class)
class EarthquakeCheckControllerTest {

  @Test
  void schedulerHeaderLabelsTriggerWithoutBeingAnAuthenticationMechanism() throws Exception {
    when(earthquakeCheckService.runCheck(
            com.ec4tes.earthquake.job.repository.JobExecutionTrigger.SCHEDULED))
        .thenReturn(new EarthquakeCheckResult("scheduled", 0, 0, 0, 0));
    mockMvc
        .perform(post("/internal/jobs/earthquake-check").header("X-CloudScheduler", "true"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.jobId").value("scheduled"));
  }

  @Test
  void unexpectedErrorsNeverExposeExceptionText() throws Exception {
    when(earthquakeCheckService.runCheck())
        .thenThrow(new IllegalStateException("private-secret-data"));
    mockMvc
        .perform(post("/internal/jobs/earthquake-check"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
        .andExpect(jsonPath("$.message").value("Request could not be completed"))
        .andExpect(jsonPath("$.trace").doesNotExist());
  }

  @Test
  void storageErrorsAreUnavailable() throws Exception {
    when(earthquakeCheckService.runCheck())
        .thenThrow(
            new com.ec4tes.earthquake.persistence.exception.FirestorePersistenceException(
                "private", new RuntimeException("secret")));
    mockMvc
        .perform(post("/internal/jobs/earthquake-check"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("PERSISTENCE_ERROR"));
  }

  @Test
  void rateLimitDoesNotExposeProviderResponse() throws Exception {
    when(earthquakeCheckService.runCheck())
        .thenThrow(new com.ec4tes.earthquake.client.afad.exception.AfadHttpException(429));
    mockMvc
        .perform(post("/internal/jobs/earthquake-check"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("UPSTREAM_RATE_LIMIT"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                .string("Retry-After", "60"));
  }

  @Test
  void invalidTriggerIsValidationError() throws Exception {
    mockMvc
        .perform(post("/internal/jobs/earthquake-check").header("X-CloudScheduler", "invalid"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
  }

  @Autowired private MockMvc mockMvc;

  @MockitoBean private EarthquakeCheckService earthquakeCheckService;

  @Test
  void shouldRunEarthquakeCheckAndReturnSummary() throws Exception {

    EarthquakeCheckResult result = new EarthquakeCheckResult("job-123", 8, 2, 2, 0);

    when(earthquakeCheckService.runCheck()).thenReturn(result);

    mockMvc
        .perform(post("/internal/jobs/earthquake-check"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.jobId").value("job-123"))
        .andExpect(jsonPath("$.foundCount").value(8))
        .andExpect(jsonPath("$.eligibleCount").value(2))
        .andExpect(jsonPath("$.sentCount").value(2))
        .andExpect(jsonPath("$.failedCount").value(0));
  }

  @Test
  void shouldReturnConflictWhenEarthquakeCheckIsAlreadyRunning() throws Exception {

    when(earthquakeCheckService.runCheck()).thenThrow(new EarthquakeCheckAlreadyRunningException());

    mockMvc
        .perform(post("/internal/jobs/earthquake-check"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("EARTHQUAKE_CHECK_ALREADY_RUNNING"))
        .andExpect(jsonPath("$.message").value("An earthquake check is already running"));
  }

  @Test
  void shouldReturnBadGatewayWhenAfadFails() throws Exception {

    when(earthquakeCheckService.runCheck())
        .thenThrow(new AfadConnectionException(new RuntimeException("connection failed")));

    mockMvc
        .perform(post("/internal/jobs/earthquake-check"))
        .andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.code").value("AFAD_SERVICE_ERROR"))
        .andExpect(jsonPath("$.message").value("Earthquake data could not be retrieved"));
  }
}
