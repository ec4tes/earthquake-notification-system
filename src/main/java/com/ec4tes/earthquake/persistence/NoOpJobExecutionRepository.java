package com.ec4tes.earthquake.persistence;

import com.ec4tes.earthquake.job.repository.JobExecutionRecord;
import com.ec4tes.earthquake.job.repository.JobExecutionRepository;
import java.util.Objects;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(
    prefix = "app.firestore",
    name = "enabled",
    havingValue = "false",
    matchIfMissing = true)
public class NoOpJobExecutionRepository implements JobExecutionRepository {

  @Override
  public void save(JobExecutionRecord record) {
    Objects.requireNonNull(record, "Job execution record must not be null");
  }
}
