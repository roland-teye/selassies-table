package com.selassies.table.service;

import com.selassies.table.dto.ReservationDetails;

public record BookingResult(ReservationDetails reservation, boolean replayed) {
}