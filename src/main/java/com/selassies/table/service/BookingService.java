package com.selassies.table.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import com.selassies.table.config.ReservationProperties;
import com.selassies.table.dto.AvailableTable;
import com.selassies.table.dto.CreateReservationRequest;
import com.selassies.table.dto.ReservationDetails;
import com.selassies.table.dto.ReservationHistoryEntry;
import com.selassies.table.dto.ReservationRequest;
import com.selassies.table.event.ReservationCancelledEvent;
import com.selassies.table.exception.BusinessRuleException;
import com.selassies.table.exception.InvalidRequestException;
import com.selassies.table.exception.NotFoundException;
import com.selassies.table.exception.SlotUnavailableException;
import com.selassies.table.model.DiningTable;
import com.selassies.table.model.IdempotencyRecord;
import com.selassies.table.model.Reservation;
import com.selassies.table.model.ReservationChannel;
import com.selassies.table.model.ReservationEvent;
import com.selassies.table.model.ReservationEventType;
import com.selassies.table.model.ReservationStatus;
import com.selassies.table.repository.DiningTableRepository;
import com.selassies.table.repository.IdempotencyRepository;
import com.selassies.table.repository.ReservationEventRepository;
import com.selassies.table.repository.ReservationRepository;

import tools.jackson.databind.json.JsonMapper;

@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);
    private static final JsonMapper CANONICAL_JSON = JsonMapper.builder().build();
    private static final Pattern UUID_FORMAT =
            Pattern.compile("^[0-9a-fA-F]{8}-([0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}$");
    private static final String KEY_FIELD = "Idempotency-Key";

    private final ReservationRepository reservations;
    private final DiningTableRepository tables;
    private final IdempotencyRepository idempotency;
    private final ReservationEventRepository events;
    private final ApplicationEventPublisher publisher;
    private final ReservationProperties properties;
    private final Clock clock;

    // Every write to reservations, from v1 or v2, happens while holding this lock.
    private final Object bookingLock = new Object();

    public BookingService(ReservationRepository reservations, DiningTableRepository tables,
                          IdempotencyRepository idempotency, ReservationEventRepository events,
                          ApplicationEventPublisher publisher,
                          ReservationProperties properties, Clock clock) {
        this.reservations = reservations;
        this.tables = tables;
        this.idempotency = idempotency;
        this.events = events;
        this.publisher = publisher;
        this.properties = properties;
        this.clock = clock;
    }

    public BookingResult create(String idempotencyKey, CreateReservationRequest rawRequest) {
        String key = parseKey(idempotencyKey);
        CreateReservationRequest request = normalise(rawRequest);
        String fingerprint = fingerprint(request);

        synchronized (bookingLock) {
            Optional<IdempotencyRecord> previous = findLiveRecord(key);
            if (previous.isPresent()) {
                IdempotencyRecord record = previous.get();
                if (!record.fingerprint().equals(fingerprint)) {
                    throw new BusinessRuleException(KEY_FIELD,
                         "was already used for a different reservation request");
                }
                log.info("Replayed create for reservation {}", record.snapshot().getId());
                return new BookingResult(toDetails(record.snapshot()), true);
            }

            DiningTable table = tables.findById(request.tableId())
                    .orElseThrow(() -> new BusinessRuleException("tableId",
                            "table " + request.tableId() + " does not exist"));
            if (request.partySize() > table.getSeats()) {
                throw new BusinessRuleException("partySize", "party of " + request.partySize()
                    + " does not fit table " + table.getId() + ", which seats " + table.getSeats());
            }
            LocalDateTime start = request.date().atTime(request.time());
            checkBookable(start);
            LocalDateTime end = start.plus(properties.seatingDuration());
            if (!isSlotFree(request.tableId(), start, end)) {
                log.info("Slot conflict on table {} at {}", request.tableId(), start);
                throw new SlotUnavailableException(request.tableId(), request.date(),
                    request.time(), request.partySize());
            }

            Instant now = clock.instant();
            Reservation saved = reservations.save(
                new Reservation(null, request.tableId(), request.date(), request.time(), end,
                request.partySize(), request.guestName(), request.phone(),
                ReservationStatus.CONFIRMED, now));
            events.append(new ReservationEvent(saved.getId(), ReservationEventType.CREATED, now,
                    ReservationChannel.API_V2, key, describe(saved)));
            idempotency.saveIfAbsent(new IdempotencyRecord(key, fingerprint, saved, now));

            log.info("Created reservation {} on table {}", saved.getId(), saved.getTableId());
            return new BookingResult(toDetails(saved), false);
        }
    }

    public List<ReservationDetails> list(LocalDate date, ReservationStatus status) {
        List<Reservation> found = date == null ? reservations.findAll() : reservations.findByDate(date);
        return found.stream()
                .filter(r -> status == null || r.getStatus() == status)
                .sorted(Comparator.comparing(Reservation::startsAt).thenComparing(Reservation::getId))
                .map(BookingService::toDetails)
                .toList();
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
            cancelled = markCancelled(current, ReservationChannel.API_V2);
        }
        publishCancelled(cancelled);
        return toDetails(cancelled);
    }

    public List<ReservationHistoryEntry> history(Long id) {
        List<ReservationEvent> found = events.findByReservationId(id);
        if (found.isEmpty() && reservations.findById(id).isEmpty()) {
            throw new NotFoundException("Reservation " + id + " not found");
        }
        return found.stream()
                .map(e -> new ReservationHistoryEntry(
                    e.type(), e.at(), e.channel(), e.idempotencyKey(), e.detail()
                ))
                .toList();
    }

    // True if no active reservation on the table overlaps the window [start, end).
    public boolean isSlotFree(Long tableId, LocalDateTime start, LocalDateTime end) {
        return reservations
                .findActiveByTableBetween(tableId, start.toLocalDate().minusDays(1), end.toLocalDate())
                .stream()
                .noneMatch(existing -> start.isBefore(existing.getEndsAt()) && existing.startsAt().isBefore(end));
    }

    public Reservation createLegacy(ReservationRequest request) {
        synchronized (bookingLock) {
            requireTableForLegacy(request.tableId());
            Instant now = clock.instant();
            Reservation saved = reservations.save(new Reservation(null, request.tableId(), request.date(),
                    request.time(), endFor(request), request.partySize(), request.guestName(), request.phone(),
                    ReservationStatus.CONFIRMED, now));
            events.append(new ReservationEvent(saved.getId(), ReservationEventType.CREATED, now,
                    ReservationChannel.API_V1, null, describe(saved)));
            return saved;
        }
    }

    public Reservation updateLegacy(Long id, ReservationRequest request) {
        synchronized (bookingLock) {
            Reservation current = findActive(id);
            requireTableForLegacy(request.tableId());
            Reservation saved = reservations.save(new Reservation(id, request.tableId(), request.date(),
                    request.time(), endFor(request), request.partySize(), request.guestName(), request.phone(),
                    current.getStatus(), current.getCreatedAt()));
            events.append(new ReservationEvent(id, ReservationEventType.UPDATED, clock.instant(),
                    ReservationChannel.API_V1, null, "from " + describe(current)
                    + " to " + describe(saved)));
            return saved;
        }
    }

    public void cancelLegacy(Long id) {
        Reservation cancelled;
        synchronized (bookingLock) {
            cancelled = markCancelled(findActive(id), ReservationChannel.API_V1);
        }
        publishCancelled(cancelled);
    }

    private Reservation markCancelled(Reservation current, ReservationChannel channel) {
        Reservation cancelled = reservations.save(current.cancelled());
        events.append(new ReservationEvent(current.getId(), ReservationEventType.CANCELLED, clock.instant(),
                channel, null, "Cancelled"));
        log.info("Cancelled reservation {} via {}", current.getId(), channel);
        return cancelled;
    }

    // Called after the lock is released.
    private void publishCancelled(Reservation reservation) {
        publisher.publishEvent(new ReservationCancelledEvent(reservation.getId(), reservation.getTableId(),
                reservation.getDate(), reservation.getTime()));
    }

    private void checkBookable(LocalDateTime start) {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), properties.restaurantZone());
        if (!start.isAfter(now)) {
            String field = start.toLocalDate().isBefore(now.toLocalDate()) ? "date" : "time";
            throw new BusinessRuleException(field, "must be in the future");
        }
        LocalTime time = start.toLocalTime();
        if (time.isBefore(properties.firstSeating()) || time.isAfter(properties.lastSeating())) {
            throw new BusinessRuleException("time",
                    "must be between " + properties.firstSeating() + " and " + properties.lastSeating());
        }
    }

    public List<AvailableTable> availableTables(LocalDate date, LocalTime time, int partySize) {
        LocalDateTime start = date.atTime(time);
        checkBookable(start);
        LocalDateTime end = start.plus(properties.seatingDuration());

        return tables.findAll().stream()
                .filter(table -> table.getSeats() >= partySize)
                .filter(table -> isSlotFree(table.getId(), start, end))
                .sorted(Comparator.comparingInt(DiningTable::getSeats).thenComparing(DiningTable::getId))
                .map(table -> new AvailableTable(table.getId(), table.getLabel(), table.getSeats(),
                        table.getArea(), end))
                .toList();
    }

    private LocalDateTime endFor(ReservationRequest request) {
        return request.date().atTime(request.time()).plus(properties.seatingDuration());
    }

    private void requireTableForLegacy(Long tableId) {
        if (!tables.existsById(tableId)) {
            throw new NotFoundException("Table " + tableId + " not found"); // v1 keeps its 404
        }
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

    private Reservation findActive(Long id) {
        Reservation reservation = find(id);
        if (!reservation.isActive()) {
            throw new NotFoundException("Reservation " + id + " not found"); // to v1, cancelled = gone
        }
        return reservation;
    }

    private static String parseKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new InvalidRequestException(KEY_FIELD, "header is required");
        }
        String trimmed = rawKey.trim();
        if (!UUID_FORMAT.matcher(trimmed).matches()) {
            throw new InvalidRequestException(KEY_FIELD, "must be a UUID");
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    private static CreateReservationRequest normalise(CreateReservationRequest request) {
        return new CreateReservationRequest(request.tableId(), request.date(), request.time(),
                request.partySize(), request.guestName().trim(), request.phone().trim());
    }

    static String fingerprint(CreateReservationRequest request) {
        Map<String, Object> canonical = new TreeMap<>();
        canonical.put("date", request.date().toString());
        canonical.put("guestName", request.guestName());
        canonical.put("partySize", request.partySize());
        canonical.put("phone", request.phone());
        canonical.put("tableId", request.tableId());
        canonical.put("time", request.time().toString());
        String json = CANONICAL_JSON.writeValueAsString(canonical);
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                                .digest(json.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every JVM", e);
        }
    }

    private static String describe(Reservation reservation) {
        return "table " + reservation.getTableId() + ", " + reservation.getDate()
                + " " + reservation.getTime() + ", party of " + reservation.getPartySize();
    }

    static ReservationDetails toDetails(Reservation reservation) {
        return new ReservationDetails(reservation.getId(), reservation.getTableId(),
                reservation.getDate(), reservation.getTime(), reservation.getEndsAt(),
                reservation.getPartySize(), reservation.getGuestName(), reservation.getPhone(),
                reservation.getStatus(), reservation.getCreatedAt());
    }
}