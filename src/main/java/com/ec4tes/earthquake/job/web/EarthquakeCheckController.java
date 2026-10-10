package com.ec4tes.earthquake.job.web;

import com.ec4tes.earthquake.job.domain.EarthquakeCheckResult;
import com.ec4tes.earthquake.job.service.EarthquakeCheckService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Manuel ve zamanlayıcı tarafından tetiklenen deprem kontrolleri için kullanılan dahili endpoint.
 *
 * <p>Güvenlik kararı: Bu endpoint geliştirme aşamasında kimlik doğrulama olmadan kullanılabilir.
 * Production ortamında public olarak erişime açılmadan önce Issue 24 kapsamında korunacaktır.
 */
@RestController
@RequestMapping("/internal/jobs")
public class EarthquakeCheckController {

  private final EarthquakeCheckService earthquakeCheckService;

  public EarthquakeCheckController(EarthquakeCheckService earthquakeCheckService) {
    this.earthquakeCheckService = earthquakeCheckService;
  }

  @PostMapping("/earthquake-check")
  public ResponseEntity<EarthquakeCheckResult> runEarthquakeCheck() {

    EarthquakeCheckResult result = earthquakeCheckService.runCheck();

    return ResponseEntity.ok(result);
  }
}
