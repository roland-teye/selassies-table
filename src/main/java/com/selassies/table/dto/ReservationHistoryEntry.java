package com.selassies.table.dto;

import com.selassies.table.model.ReservationEventType;

import java.time.Instant;

public record ReservationHistoryEntry(ReservationEventType type, Instant at,
                                      String idempotencyKey, String detail) {
}