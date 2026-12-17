package com.selassies.table.dto;

import java.time.LocalDate;
import java.time.LocalTime;

import org.springframework.format.annotation.DateTimeFormat;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record AvailabilityRequest(
        @Schema(example = "2030-12-24", description = "Restaurant-local date")
        @NotNull @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,

        @Schema(type = "string", example = "19:30", description = "Restaurant-local start time, HH:mm")
        @NotNull @DateTimeFormat(pattern = "HH:mm") LocalTime time,

        @Schema(example = "3", minimum = "1", maximum = "20")
        @NotNull @Min(1) @Max(20) Integer partySize) {
}