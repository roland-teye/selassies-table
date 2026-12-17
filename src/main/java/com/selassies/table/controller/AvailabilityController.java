package com.selassies.table.controller;

import java.util.List;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.selassies.table.dto.AvailabilityRequest;
import com.selassies.table.dto.AvailableTable;
import com.selassies.table.service.BookingService;
import com.selassies.table.web.GlobalExceptionHandler.ApiError;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Availability v2", description = "Find tables that can be booked")
@RestController
@RequestMapping("/api/v2/availability")
public class AvailabilityController {

    private final BookingService bookingservice;

    public AvailabilityController(BookingService bookingservice) {
        this.bookingservice = bookingservice;
    }

    @Operation(summary = "Find free tables",
            description = "Tables that seat the party and are free for the whole seating window, smallest first. "
                    + "A snapshot: a listed table can still be booked by someone else before you book it.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Free tables; empty if none",
                    content = @Content(mediaType = "application/json",
                            array = @ArraySchema(schema = @Schema(implementation = AvailableTable.class)))),
            @ApiResponse(responseCode = "400", description = "Parameter missing or wrongly formatted",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "422", description = "Time in the past or outside seating hours",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ApiError.class)))
    })
    @GetMapping
    public List<AvailableTable> find(@ParameterObject @Valid @ModelAttribute AvailabilityRequest request) {
        return bookingservice.availableTables(request.date(), request.time(), request.partySize());
    }
}