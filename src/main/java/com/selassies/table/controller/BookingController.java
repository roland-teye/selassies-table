package com.selassies.table.controller;

import java.net.URI;
import java.util.List;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import com.selassies.table.dto.CreateReservationRequest;
import com.selassies.table.dto.ReservationDetails;
import com.selassies.table.dto.ReservationHistoryEntry;
import com.selassies.table.dto.ReservationListRequest;
import com.selassies.table.service.BookingResult;
import com.selassies.table.service.BookingService;
import com.selassies.table.web.GlobalExceptionHandler.ApiError;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Reservations v2", description = "Retry-safe reservations with conflict detection and full history")
@RestController
@RequestMapping("/api/v2/reservations")
public class BookingController {

    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private final BookingService bookings;

    public BookingController(BookingService bookings) {
        this.bookings = bookings;
    }

     @Operation(summary = "Reserve a table",
            description = "Creates a confirmed reservation. If a request with the same Idempotency-Key and the same "
                    + "body has already succeeded in the last 24 hours, the original 201 is returned again and no "
                    + "second reservation is created.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Created, or a retry of an earlier create replayed",
                    headers = {
                            @Header(name = "Location", description = "URI of the reservation",
                                    schema = @Schema(type = "string", format = "uri")),
                            @Header(name = REPLAYED_HEADER,
                                    description = "Present, with value `true`, only when this response is a replay",
                                    schema = @Schema(type = "string", allowableValues = "true"))},
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ReservationDetails.class))),
            @ApiResponse(responseCode = "400",
                    description = "Invalid body, malformed JSON, or Idempotency-Key missing or not a UUID",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ApiError.class),
                            examples = @ExampleObject(value = ApiExamples.BAD_REQUEST))),
            @ApiResponse(responseCode = "409",
                    description = "The table already has a reservation that overlaps this time. "
                            + "`details` carries the requested slot.",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ApiError.class),
                            examples = @ExampleObject(value = ApiExamples.CONFLICT))),
            @ApiResponse(responseCode = "422",
                    description = "Unknown table, party larger than the table, time in the past or outside seating "
                            + "hours, or Idempotency-Key reused with a different body",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ApiError.class),
                            examples = @ExampleObject(value = ApiExamples.UNPROCESSABLE)))
    })

    @PostMapping
    public ResponseEntity<ReservationDetails> create(
            @Parameter(description = "A new UUID for each booking attempt; send the same value on every retry",
                    required = true, example = "6f1c2a7e-3b4d-4c8e-9f10-112233445566",
                    schema = @Schema(type = "string", format = "uuid"))
            @RequestHeader(IDEMPOTENCY_KEY_HEADER) String idempotencyKey,
            @Valid @RequestBody CreateReservationRequest request) {
        BookingResult result = bookings.create(idempotencyKey, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(result.reservation().id()).toUri();

        ResponseEntity.BodyBuilder response = ResponseEntity.created(location);
        if (result.replayed()) {
            response.header(REPLAYED_HEADER, "true");
        }
        return response.body(result.reservation());
    }

    @Operation(summary = "List reservations",
                description = "All reservations from v1 and v2, including cancelled ones, in time order. "
                        + "Filter by date, status, or both.")
        @ApiResponses({
                @ApiResponse(responseCode = "200", description = "Reservations; empty if none match",
                        content = @Content(mediaType = "application/json",
                                array = @ArraySchema(schema = @Schema(implementation = ReservationDetails.class)))),
                @ApiResponse(responseCode = "400", description = "Malformed date or unknown status",
                        content = @Content(mediaType = "application/json",
                                schema = @Schema(implementation = ApiError.class),
                                examples = @ExampleObject(value = ApiExamples.BAD_REQUEST)))
        })
        @GetMapping
        public List<ReservationDetails> list(@ParameterObject @Valid @ModelAttribute ReservationListRequest query) {
        return bookings.list(query.date(), query.status());
        }

    @Operation(summary = "Get a reservation", description = "Returns confirmed and cancelled reservations.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Found",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ReservationDetails.class))),
            @ApiResponse(responseCode = "404", description = "No such reservation",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ApiError.class),
                            examples = @ExampleObject(value = ApiExamples.NOT_FOUND)))
    })
    @GetMapping("/{id}")
    public ReservationDetails get(@PathVariable Long id) {
        return bookings.get(id);
    }

    @Operation(summary = "Cancel a reservation",
            description = "Marks the reservation CANCELLED and keeps it. Idempotent: cancelling an already-cancelled "
                    + "reservation returns 200 with the same state and records nothing new.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Cancelled (now or earlier)",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ReservationDetails.class))),
            @ApiResponse(responseCode = "404", description = "No such reservation",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ApiError.class),
                            examples = @ExampleObject(value = ApiExamples.NOT_FOUND)))
    })
    @PostMapping("/{id}/cancellation")
    public ReservationDetails cancel(@PathVariable Long id) {
        return bookings.cancel(id);
    }

    @Operation(summary = "Get a reservation's history",
            description = "Every change to the reservation, oldest first, from v1 and v2. Never edited or deleted.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "History",
                    content = @Content(mediaType = "application/json",
                            array = @ArraySchema(schema = @Schema(implementation = ReservationHistoryEntry.class)))),
            @ApiResponse(responseCode = "404", description = "No such reservation and no history",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ApiError.class),
                            examples = @ExampleObject(value = ApiExamples.NOT_FOUND)))
    })
    @GetMapping("/{id}/history")
    public List<ReservationHistoryEntry> history(@PathVariable Long id) {
        return bookings.history(id);
    }
}