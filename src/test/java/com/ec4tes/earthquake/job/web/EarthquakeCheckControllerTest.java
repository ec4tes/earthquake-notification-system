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
