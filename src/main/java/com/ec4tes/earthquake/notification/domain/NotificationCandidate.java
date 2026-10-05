package com.ec4tes.earthquake.notification.domain;

import com.ec4tes.earthquake.earthquake.domain.Earthquake;

public record NotificationCandidate(Earthquake earthquake, double distanceKm) {}
