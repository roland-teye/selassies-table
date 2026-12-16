package com.selassies.table.controller;

import com.selassies.table.dto.CreateReservationRequest;
import com.selassies.table.dto.ReservationDetails;
import com.selassies.table.dto.ReservationHistoryEntry;
import com.selassies.table.service.BookingResult;
import com.selassies.table.service.BookingService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/v2/reservations")
public class BookingController {

    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private final BookingService bookings;

    public BookingController(BookingService bookings) {
        this.bookings = bookings;
    }

    @PostMapping
    public ResponseEntity<ReservationDetails> create(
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

    @GetMapping("/{id}")
    public ReservationDetails get(@PathVariable Long id) {
        return bookings.get(id);
    }

    @PostMapping("/{id}/cancellation")
    public ReservationDetails cancel(@PathVariable Long id) {
        return bookings.cancel(id);
    }

    @GetMapping("/{id}/history")
    public List<ReservationHistoryEntry> history(@PathVariable Long id) {
        return bookings.history(id);
    }
}