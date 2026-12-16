package com.selassies.table.repository;

import com.selassies.table.model.IdempotencyRecord;
import com.selassies.table.model.Reservation;
import com.selassies.table.model.ReservationStatus;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.*;

class IdempotencyRepositoryTest {

    private final IdempotencyRepository repository = new IdempotencyRepository();

    private static IdempotencyRecord record(String key, String fingerprint, Instant at) {
        Reservation r = new Reservation(1L, 3L, LocalDate.of(2030, 12, 24), LocalTime.of(19, 30),
                LocalDateTime.of(2030, 12, 24, 21, 30), 3, "Yaa Boateng", "0209988776",
                ReservationStatus.CONFIRMED, at);
        return new IdempotencyRecord(key, fingerprint, r, at);
    }

    @Test
    void neverReplacesAnExistingRecord() {
        IdempotencyRecord first = record("k1", "F1", Instant.now());
        assertTrue(repository.saveIfAbsent(first).isEmpty());

        var existing = repository.saveIfAbsent(record("k1", "F2", Instant.now()));

        assertEquals(first, existing.orElseThrow());
        assertEquals("F1", repository.findByKey("k1").orElseThrow().fingerprint());
    }

    @Test
    void deletesRecordsOlderThanTheCutoff() {
        Instant now = Instant.parse("2026-12-15T12:00:00Z");
        repository.saveIfAbsent(record("old", "F", now.minusSeconds(90_000)));
        repository.saveIfAbsent(record("new", "F", now.minusSeconds(60)));

        repository.deleteCreatedBefore(now.minusSeconds(86_400));

        assertTrue(repository.findByKey("old").isEmpty());
        assertTrue(repository.findByKey("new").isPresent());
    }
}