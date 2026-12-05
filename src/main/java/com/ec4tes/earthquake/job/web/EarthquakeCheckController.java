package com.ec4tes.earthquake.job.web;

import com.ec4tes.earthquake.job.domain.EarthquakeCheckResult;
import com.ec4tes.earthquake.job.repository.JobExecutionTrigger;
import com.ec4tes.earthquake.job.service.EarthquakeCheckService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Manuel ve zamanlayıcı tarafından tetiklenen deprem kontrolleri için kullanılan dahili endpoint.
 *
 * <p>Production access is enforced by Cloud Run IAM/OIDC, before this controller. Scheduler headers
 * label the trigger only; they never grant access.
 */
@RestController
@RequestMapping("/internal/jobs")
public class EarthquakeCheckController {

  private final EarthquakeCheckService earthquakeCheckService;

  public EarthquakeCheckController(EarthquakeCheckService earthquakeCheckService) {
    this.earthquakeCheckService = earthquakeCheckService;
  }

  @PostMapping("/earthquake-check")
  public ResponseEntity<EarthquakeCheckResult> runEarthquakeCheck(
      @RequestHeader(name = "X-CloudScheduler", defaultValue = "false") boolean scheduled) {

    EarthquakeCheckResult result =
        scheduled
            ? earthquakeCheckService.runCheck(JobExecutionTrigger.SCHEDULED)
            : earthquakeCheckService.runCheck();

    return ResponseEntity.ok(result);
  }
}
