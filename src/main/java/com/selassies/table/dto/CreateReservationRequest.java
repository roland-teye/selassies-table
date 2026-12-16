package com.selassies.table.dto;

import java.time.LocalDate;
import java.time.LocalTime;

import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateReservationRequest(
        @NotNull Long tableId,
        @NotNull @FutureOrPresent LocalDate date,
        @NotNull LocalTime time,
        @NotNull @Min(1) @Max(20) Integer partySize,
        @NotBlank @Size(max = 100) String guestName,
        @Pattern(
            regexp = "^(?:\\+233|233|0)(?:2[04567]|5[0345679])\\d{7}$",
            message = "Must be a valid Ghana phone number (e.g., 0241234567 or +233241234567)"
        )
        String phone) {
}