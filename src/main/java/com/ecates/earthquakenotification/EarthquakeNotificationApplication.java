package com.ecates.earthquakenotification;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class EarthquakeNotificationApplication {

	public static void main(String[] args) {
		SpringApplication.run(EarthquakeNotificationApplication.class, args);
	}

}
