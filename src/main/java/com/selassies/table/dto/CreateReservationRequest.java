package com.selassies.table.dto;

import java.time.LocalDate;
import java.time.LocalTime;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = "A request to reserve a table")
public record CreateReservationRequest(
        @Schema(example = "3") @NotNull Long tableId,
        @Schema(example = "2030-12-24", description = "Restaurant-local date; must not be in the past")
        @NotNull LocalDate date,
        @Schema(type = "string", example = "19:30",
                description = "Restaurant-local start time, between first and last seating (12:00–23:30)")
        @NotNull LocalTime time,
        @Schema(example = "3", minimum = "1", maximum = "20",
                description = "Must not exceed the table's seats") @NotNull @Min(1) @Max(20) Integer partySize,
        @Schema(example = "Yaa Boateng") @NotBlank @Size(max = 100) String guestName,
        @Schema(example = "0209988776") @NotBlank
        @Pattern(
            regexp = "^\\s*(?:\\+233|233|0)(?:2[04567]|5[0345679])\\d{7}\\s*$",
            message = "must be a valid Ghana phone number (e.g., 0241234567 or +233241234567)"
        )
        String phone) {
}