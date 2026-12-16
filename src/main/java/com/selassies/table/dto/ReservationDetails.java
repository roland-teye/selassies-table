package com.selassies.table.dto;

import com.selassies.table.model.ReservationStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.LocalDateTime;

public record ReservationDetails(Long id, Long tableId, LocalDate date, LocalTime time, LocalDateTime endsAt,
                                 int partySize, String guestName, String phone,
                                 ReservationStatus status, Instant createdAt) {
}