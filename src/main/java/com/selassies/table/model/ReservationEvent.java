package com.selassies.table.model;

import java.time.Instant;

public record ReservationEvent(
        Long reservationId,
        ReservationEventType type,
        Instant at,
        ReservationChannel channel,
        String idempotencyKey,
        String detail) {
}