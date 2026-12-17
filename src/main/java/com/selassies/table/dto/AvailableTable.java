package com.selassies.table.dto;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "A table that is free for the whole seating window and seats the party")
public record AvailableTable(Long tableId, String label, int seats, String area,
                             @Schema(description = "When this seating would end") LocalDateTime seatingEndsAt) {
}