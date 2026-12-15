package com.selassies.table.repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Repository;

import com.selassies.table.model.ReservationEvent;

@Repository
public class ReservationEventRepository {

    private final Map<Long, List<ReservationEvent>> store = new ConcurrentHashMap<>();

    public void append(ReservationEvent event) {
        store.compute(event.reservationId(), (id, events) -> {
            List<ReservationEvent> updated = events == null ? new ArrayList<>() : new ArrayList<>(events);
            updated.add(event);
            return List.copyOf(updated);
        });
    }

    public List<ReservationEvent> findByReservationId(Long reservationId) {
        return store.getOrDefault(reservationId, List.of());
    }
}