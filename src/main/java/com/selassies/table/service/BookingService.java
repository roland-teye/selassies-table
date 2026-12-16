package com.selassies.table.service;

import com.selassies.table.config.ReservationProperties;
import com.selassies.table.dto.CreateReservationRequest;
import com.selassies.table.dto.ReservationDetails;
import com.selassies.table.dto.ReservationHistoryEntry;
import com.selassies.table.event.ReservationCancelledEvent;
import com.selassies.table.exception.BusinessRuleException;
import com.selassies.table.exception.NotFoundException;
import com.selassies.table.exception.SlotUnavailableException;
import com.selassies.table.model.*;
import com.selassies.table.repository.DiningTableRepository;
import com.selassies.table.repository.IdempotencyRepository;
import com.selassies.table.repository.ReservationEventRepository;
import com.selassies.table.repository.ReservationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);

    private final ReservationRepository reservations;
    private final DiningTableRepository tables;
    private final IdempotencyRepository idempotency;
    private final ReservationEventRepository events;
    private final ApplicationEventPublisher publisher;
    private final ReservationProperties properties;
    private final Clock clock;

    // One lock for every booking change: check-then-save must not interleave.
    private final Object bookingLock = new Object();

    public BookingService(ReservationRepository reservations, DiningTableRepository tables,
                          IdempotencyRepository idempotency, ReservationEventRepository events,
                          ApplicationEventPublisher publisher, ReservationProperties properties, Clock clock) {
        this.reservations = reservations;
        this.tables = tables;
        this.idempotency = idempotency;
        this.events = events;
        this.publisher = publisher;
        this.properties = properties;
        this.clock = clock;
    }

    public BookingResult create(String idempotencyKey, CreateReservationRequest request) {
        String fingerprint = fingerprint(request);

        synchronized (bookingLock) {
            Optional<IdempotencyRecord> previous = findLiveRecord(idempotencyKey);
            if (previous.isPresent()) {
                IdempotencyRecord record = previous.get();
                if (!record.fingerprint().equals(fingerprint)) {
                    throw new BusinessRuleException(
                            "Idempotency-Key was already used for a different reservation request");
                }
                log.info("Replayed create for reservation {}", record.snapshot().getId());
                return new BookingResult(toDetails(record.snapshot()), true);
            }

            DiningTable table = tables.findById(request.tableId())
                    .orElseThrow(() -> new NotFoundException("Table " + request.tableId() + " not found"));
            if (request.partySize() > table.getSeats()) {
                throw new BusinessRuleException("Party of " + request.partySize() + " does not fit table "
                        + table.getId() + ", which seats " + table.getSeats());
            }
            if (!isSlotFree(request.tableId(), request.date(), request.time())) {
                throw new SlotUnavailableException(request.tableId(), request.date(), request.time(),
                        request.partySize());
            }

            Instant now = clock.instant();
            Reservation saved = reservations.save(new Reservation(null, request.tableId(), request.date(),
                    request.time(), request.partySize(), request.guestName(), request.phone(),
                    ReservationStatus.CONFIRMED, now));
            events.append(new ReservationEvent(saved.getId(), ReservationEventType.CREATED, now, idempotencyKey,
                    "Party of " + saved.getPartySize() + " at table " + saved.getTableId()
                            + " on " + saved.getDate() + " " + saved.getTime()));
            idempotency.saveIfAbsent(new IdempotencyRecord(idempotencyKey, fingerprint, saved, now));

            log.info("Created reservation {} on table {}", saved.getId(), saved.getTableId());
            return new BookingResult(toDetails(saved), false);
        }
    }

    public ReservationDetails get(Long id) {
        return toDetails(find(id));
    }

    public ReservationDetails cancel(Long id) {
        Reservation cancelled;
        synchronized (bookingLock) {
            Reservation current = find(id);
            if (!current.isActive()) {
                return toDetails(current); // already cancelled: same end state, no new event
            }
            cancelled = reservations.save(current.cancelled());
            events.append(new ReservationEvent(id, ReservationEventType.CANCELLED, clock.instant(), null,
                    "Cancelled"));
        }
        // Published outside the lock so listeners (the future waitlist) never run while holding it.
        publisher.publishEvent(new ReservationCancelledEvent(cancelled.getId(), cancelled.getTableId(),
                cancelled.getDate(), cancelled.getTime()));
        log.info("Cancelled reservation {}", id);
        return toDetails(cancelled);
    }

    public List<ReservationHistoryEntry> history(Long id) {
        List<ReservationEvent> found = events.findByReservationId(id);
        if (found.isEmpty() && reservations.findById(id).isEmpty()) {
            throw new NotFoundException("Reservation " + id + " not found");
        }
        return found.stream()
                .map(e -> new ReservationHistoryEntry(e.type(), e.at(), e.idempotencyKey(), e.detail()))
                .toList();
    }

    /** True if no active reservation on the table overlaps the seating window starting at {@code start}. */
    public boolean isSlotFree(Long tableId, LocalDate date, LocalTime start) {
        LocalDateTime newStart = date.atTime(start);
        LocalDateTime newEnd = newStart.plus(properties.seatingDuration());
        return reservations.findActiveByTableAndDate(tableId, date).stream().noneMatch(existing -> {
            LocalDateTime existingStart = existing.getDate().atTime(existing.getTime());
            LocalDateTime existingEnd = existingStart.plus(properties.seatingDuration());
            return newStart.isBefore(existingEnd) && existingStart.isBefore(newEnd);
        });
    }

    private Optional<IdempotencyRecord> findLiveRecord(String key) {
        Optional<IdempotencyRecord> record = idempotency.findByKey(key);
        if (record.isPresent() && record.get().isExpired(clock.instant(), properties.idempotencyTtl())) {
            idempotency.deleteByKey(key);
            return Optional.empty();
        }
        return record;
    }

    private Reservation find(Long id) {
        return reservations.findById(id)
                .orElseThrow(() -> new NotFoundException("Reservation " + id + " not found"));
    }

    static String fingerprint(CreateReservationRequest r) {
        String canonical = String.join("\u001F",
                String.valueOf(r.tableId()), String.valueOf(r.date()), String.valueOf(r.time()),
                String.valueOf(r.partySize()), r.guestName(), r.phone());
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every JVM", e);
        }
    }

    static ReservationDetails toDetails(Reservation r) {
        return new ReservationDetails(r.getId(), r.getTableId(), r.getDate(), r.getTime(), r.getPartySize(),
                r.getGuestName(), r.getPhone(), r.getStatus(), r.getCreatedAt());
    }
}