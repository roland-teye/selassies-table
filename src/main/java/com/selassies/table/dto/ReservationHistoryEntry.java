package com.selassies.table.dto;

import com.selassies.table.model.ReservationEventType;
import com.selassies.table.model.ReservationChannel;

import java.time.Instant;

public record ReservationHistoryEntry(ReservationEventType type, Instant at, ReservationChannel channel,
                                      String idempotencyKey, String detail) {
}