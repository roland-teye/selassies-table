package com.selassies.table.service;

import com.selassies.table.dto.ReservationRequest;
import com.selassies.table.dto.ReservationResponse;
import com.selassies.table.exception.NotFoundException;
import com.selassies.table.model.Reservation;
import com.selassies.table.repository.ReservationRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

@Service
public class ReservationService {

    private final ReservationRepository reservations;
    private final BookingService bookings;

    public ReservationService(ReservationRepository reservations, BookingService bookings) {
        this.reservations = reservations;
        this.bookings = bookings;
    }

    public List<ReservationResponse> list(LocalDate date) {
        List<Reservation> found = date == null ? reservations.findAll() : reservations.findByDate(date);
        return found.stream().filter(Reservation::isActive).map(ReservationService::toResponse).toList();
    }

    public ReservationResponse get(Long id) {
        return reservations.findById(id)
                .filter(Reservation::isActive)
                .map(ReservationService::toResponse)
                .orElseThrow(() -> new NotFoundException("Reservation " + id + " not found"));
    }

    public ReservationResponse create(ReservationRequest request) {
        return toResponse(bookings.createLegacy(request));
    }

    public ReservationResponse update(Long id, ReservationRequest request) {
        return toResponse(bookings.updateLegacy(id, request));
    }

    public void delete(Long id) {
        bookings.cancelLegacy(id);
    }

    static ReservationResponse toResponse(Reservation r) {
        return new ReservationResponse(r.getId(), r.getTableId(), r.getDate(), r.getTime(),
                r.getPartySize(), r.getGuestName(), r.getPhone());
    }
}