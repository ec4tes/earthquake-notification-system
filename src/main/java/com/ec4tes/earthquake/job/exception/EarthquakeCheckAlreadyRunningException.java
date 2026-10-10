package com.ec4tes.earthquake.job.exception;

public class EarthquakeCheckAlreadyRunningException extends RuntimeException {

  public EarthquakeCheckAlreadyRunningException() {
    super("Earthquake check is already running");
  }
}
