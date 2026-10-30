package com.ec4tes.earthquake.persistence.firestore.config;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.FirestoreOptions;
import java.io.IOException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(FirestoreProperties.class)
public class FirestoreConfig {

  @Bean(destroyMethod = "close")
  @ConditionalOnProperty(prefix = "app.firestore", name = "enabled", havingValue = "true")
  public Firestore firestore(FirestoreProperties properties) throws IOException {

    GoogleCredentials credentials = GoogleCredentials.getApplicationDefault();

    FirestoreOptions options =
        FirestoreOptions.newBuilder()
            .setProjectId(properties.projectId())
            .setCredentials(credentials)
            .build();

    return options.getService();
  }
}
