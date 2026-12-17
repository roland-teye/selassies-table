package com.selassies.table.config;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.format.annotation.DateTimeFormat;

@ConfigurationProperties(prefix = "selassies.reservations")
public record ReservationProperties(
        @DefaultValue("120m") Duration seatingDuration,
        @DefaultValue("24h") Duration idempotencyTtl,
        @DefaultValue("Africa/Accra") ZoneId restaurantZone,
        @DefaultValue("PT1H") Duration idempotencyPurgeInterval,
        @DefaultValue("12:00") @DateTimeFormat(pattern = "HH:mm") LocalTime firstSeating,
        @DefaultValue("23:30") @DateTimeFormat(pattern = "HH:mm") LocalTime lastSeating) {
}