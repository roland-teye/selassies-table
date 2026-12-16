package com.selassies.table.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import com.selassies.table.model.ReservationStatus;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "A reservation as stored")
public record ReservationDetails(
        Long id, Long tableId, LocalDate date,
        @Schema(type = "string", example = "19:30:00") LocalTime time,
        @Schema(description = "When the seating ends; fixed when the reservation is made") LocalDateTime endsAt,
        int partySize, String guestName, String phone,
        @Schema(description = "CONFIRMED holds the table; CANCELLED does not") ReservationStatus status,
        Instant createdAt) {
}