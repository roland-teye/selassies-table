package com.selassies.table.repository;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.stereotype.Repository;

import com.selassies.table.model.Reservation;
import com.selassies.table.model.ReservationStatus;

@Repository
public class ReservationRepository {

    private final Map<Long, Reservation> store = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();

    public ReservationRepository() {
        save(new Reservation(null, 2L, LocalDate.of(2026, 12, 12), LocalTime.of(19, 0),
                LocalDateTime.of(2026, 12, 12, 21, 0), 4, "Ama Owusu", "0244000111",
                ReservationStatus.CONFIRMED, Instant.parse("2026-12-01T09:00:00Z")));
        save(new Reservation(null, 1L, LocalDate.of(2026, 12, 12), LocalTime.of(20, 0),
                LocalDateTime.of(2026, 12, 12, 22, 0), 2, "Kofi Mensah", "0201234567",
                ReservationStatus.CONFIRMED, Instant.parse("2026-12-01T09:00:00Z")));
    }

    public List<Reservation> findAll() {
        return store.values().stream().sorted(Comparator.comparing(Reservation::getId)).toList();
    }

    public List<Reservation> findByDate(LocalDate date) {
        return findAll().stream().filter(reservation -> reservation.getDate().equals(date)).toList();
    }

    public Optional<Reservation> findById(Long id) { return Optional.ofNullable(store.get(id)); }

    public Reservation save(Reservation reservation) {
        Long id = reservation.getId() != null ? reservation.getId() : sequence.incrementAndGet();
        Reservation saved = reservation.withId(id);
        store.put(id, saved);
        return saved;
    }

    // Scans the whole in-memory store: fine for one restaurant. With a database this becomes one
    // indexed query: WHERE table_id = ? AND date BETWEEN ? AND ? AND status = 'CONFIRMED'.
    public List<Reservation> findActiveByTableBetween(Long tableId, LocalDate from, LocalDate to) {
        return findAll().stream()
                .filter(Reservation::isActive)
                .filter(reservation -> reservation.getTableId().equals(tableId))
                .filter(reservation -> !reservation.getDate().isBefore(from) && !reservation.getDate().isAfter(to))
                .toList();
    }
}
