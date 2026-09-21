package com.ec4tes.earthquake;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class EarthquakeNotificationSystemApplication {

  public static void main(String[] args) {
    SpringApplication.run(EarthquakeNotificationSystemApplication.class, args);
  }
}
