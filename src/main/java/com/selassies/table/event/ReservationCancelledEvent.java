package com.selassies.table.event;

import java.time.LocalDate;
import java.time.LocalTime;

public record ReservationCancelledEvent(Long reservationId, Long tableId, LocalDate date, LocalTime time) {
}
