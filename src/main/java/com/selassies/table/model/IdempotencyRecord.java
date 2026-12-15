package com.selassies.table.model;

import java.time.Duration;
import java.time.Instant;

public record IdempotencyRecord(
        String key,
        String fingerprint,
        Reservation snapshot,
        Instant createdAt) {

    public boolean isExpired(Instant now, Duration ttl) {
        return createdAt.plus(ttl).isBefore(now);
    }
}