package com.selassies.table.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties(prefix = "selassies.reservations")
public record ReservationProperties(
        @DefaultValue("120m") Duration seatingDuration,
        @DefaultValue("24h") Duration idempotencyTtl) {
}