package com.selassies.table.service;

import java.time.LocalDate;
import java.util.List;

import org.springframework.stereotype.Service;

import com.selassies.table.dto.ReservationRequest;
import com.selassies.table.dto.ReservationResponse;
import com.selassies.table.exception.NotFoundException;
import com.selassies.table.model.Reservation;
import com.selassies.table.repository.ReservationRepository;

@Service
public class ReservationService {

    private final ReservationRepository reservations;
    private final BookingService bookingservice;

    public ReservationService(ReservationRepository reservations, BookingService bookingservice) {
        this.reservations = reservations;
        this.bookingservice = bookingservice;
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
        return toResponse(bookingservice.createLegacy(request));
    }

    public ReservationResponse update(Long id, ReservationRequest request) {
        return toResponse(bookingservice.updateLegacy(id, request));
    }

    public void delete(Long id) {
        bookingservice.cancelLegacy(id);
    }

    static ReservationResponse toResponse(Reservation r) {
        return new ReservationResponse(r.getId(), r.getTableId(), r.getDate(), r.getTime(),
                r.getPartySize(), r.getGuestName(), r.getPhone());
    }
}