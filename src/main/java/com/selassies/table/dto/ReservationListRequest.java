package com.selassies.table.dto;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;

import com.selassies.table.model.ReservationStatus;

import io.swagger.v3.oas.annotations.media.Schema;

public record ReservationListRequest(
        @Schema(example = "2030-12-24", description = "Only reservations on this restaurant-local date")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,

        @Schema(description = "Only reservations with this status")
        ReservationStatus status) {
}