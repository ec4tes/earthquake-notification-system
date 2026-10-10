package com.ec4tes.earthquake.job.web;

import java.time.Instant;

public record JobErrorResponse(String code, String message, Instant timestamp) {}
