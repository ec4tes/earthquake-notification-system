package com.ec4tes.earthquake.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.ec4tes.earthquake.config.EarthquakeFilterProperties.DistanceBand;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.SystemEnvironmentPropertySource;

class EarthquakeFilterPropertiesTest {
  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(TestConfiguration.class)
          .withPropertyValues(
              "app.earthquake.filter.latitude=38.35",
              "app.earthquake.filter.longitude=38.31",
              "app.earthquake.filter.min-magnitude=4.5",
              "app.earthquake.filter.max-distance-km=150",
              "app.earthquake.filter.max-event-age-minutes=10");

  @Test
  void shouldKeepFixedRadiusWhenBandsAreOmitted() {
    runner.run(
        context -> {
          assertThat(context).hasNotFailed();
          assertThat(context.getBean(EarthquakeFilterProperties.class).distanceBands()).isEmpty();
        });
  }

  @Test
  void shouldBindCloudRunIndexedEnvironmentVariables() {
    runner
        .withInitializer(
            context ->
                context
                    .getEnvironment()
                    .getPropertySources()
                    .addFirst(
                        new SystemEnvironmentPropertySource(
                            "systemEnvironment",
                            Map.of(
                                "APP_EARTHQUAKE_FILTER_DISTANCEBANDS_0_MINMAGNITUDE", "6.0",
                                "APP_EARTHQUAKE_FILTER_DISTANCEBANDS_0_MAXDISTANCEKM", "300",
                                "APP_EARTHQUAKE_FILTER_DISTANCEBANDS_1_MINMAGNITUDE", "7.0",
                                "APP_EARTHQUAKE_FILTER_DISTANCEBANDS_1_MAXDISTANCEKM", "400"))))
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBean(EarthquakeFilterProperties.class).distanceBands())
                  .containsExactly(new DistanceBand(6, 300), new DistanceBand(7, 400));
            });
  }

  @Test
  void shouldFailStartupForInvalidBand() {
    runner
        .withPropertyValues(
            "app.earthquake.filter.distance-bands[0].min-magnitude=-1",
            "app.earthquake.filter.distance-bands[0].max-distance-km=0")
        .run(context -> assertThat(context).hasFailed());
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(EarthquakeFilterProperties.class)
  static class TestConfiguration {}
}
