package com.selassies.table.service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import org.junit.jupiter.api.Test;

import com.selassies.table.config.ReservationProperties;
import com.selassies.table.dto.CreateReservationRequest;
import com.selassies.table.dto.ReservationRequest;
import com.selassies.table.event.ReservationCancelledEvent;
import com.selassies.table.exception.BusinessRuleException;
import com.selassies.table.exception.SlotUnavailableException;
import com.selassies.table.model.ReservationEventType;
import com.selassies.table.model.ReservationStatus;
import com.selassies.table.repository.DiningTableRepository;
import com.selassies.table.repository.IdempotencyRepository;
import com.selassies.table.repository.ReservationEventRepository;
import com.selassies.table.repository.ReservationRepository;

class BookingServiceTest {

    private static final LocalDate XMAS = LocalDate.of(2030, 12, 24);
    private static final int THREADS = 8;

    private final MutableClock clock = new MutableClock(Instant.parse("2030-06-01T10:00:00Z"));
    private final ReservationRepository reservations = new ReservationRepository();
    private final ReservationEventRepository events = new ReservationEventRepository();
    private final List<Object> published = new CopyOnWriteArrayList<>();
    private final BookingService service = new BookingService(reservations, new DiningTableRepository(),
            new IdempotencyRepository(), events, published::add,
            new ReservationProperties(Duration.ofMinutes(120), Duration.ofHours(24), ZoneId.of("Africa/Accra"),
                    Duration.ofHours(1), LocalTime.of(12, 0), LocalTime.of(23, 30)),
            clock);

    private static CreateReservationRequest request(String time) {
        return new CreateReservationRequest(3L, XMAS, LocalTime.parse(time), 3, "Yaa Boateng", "0209988776");
    }

    private static String newKey() { return UUID.randomUUID().toString(); }

    private int activeOnTable3() {
        return reservations.findActiveByTableBetween(3L, XMAS.minusDays(1), XMAS.plusDays(1)).size();
    }

    @Test
    void sameKeyTwiceCreatesOneReservation() {
        String key = newKey();
        BookingResult first = service.create(key, request("19:30"));
        BookingResult second = service.create(key, request("19:30"));

        assertFalse(first.replayed());
        assertTrue(second.replayed());
        assertEquals(first.reservation(), second.reservation());
        assertEquals(1, activeOnTable3());
        assertEquals(1, events.findByReservationId(first.reservation().id()).size());
    }

    @Test
    void keyIsMatchedWhateverItsLetterCase() {
        String key = newKey();
        BookingResult first = service.create(key.toLowerCase(), request("19:30"));
        BookingResult second = service.create(key.toUpperCase(), request("19:30"));

        assertTrue(second.replayed());
        assertEquals(first.reservation().id(), second.reservation().id());
    }

    @Test
    void sameKeyWithDifferentBodyIsRejected() {
        String key = newKey();
        service.create(key, request("19:30"));

        BusinessRuleException ex = assertThrows(BusinessRuleException.class,
                () -> service.create(key, request("20:00")));
        assertEquals("Idempotency-Key", ex.getField());
        assertEquals(1, activeOnTable3());
    }

    @Test
    void replayReturnsTheOriginalResponseEvenAfterCancellation() {
        String key = newKey();
        BookingResult first = service.create(key, request("19:30"));
        service.cancel(first.reservation().id());

        BookingResult replay = service.create(key, request("19:30"));

        assertEquals(ReservationStatus.CONFIRMED, replay.reservation().status());
        assertEquals(ReservationStatus.CANCELLED, service.get(first.reservation().id()).status());
    }

    @Test
    void expiredKeyIsTreatedAsNewAndMeetsTheDinersOwnBooking() {
        String key = newKey();
        service.create(key, request("19:30"));
        clock.advance(Duration.ofHours(25));

        // Documented behaviour (design note §3): after 24 hours a retry is a new request.
        assertThrows(SlotUnavailableException.class, () -> service.create(key, request("19:30")));
        assertEquals(1, activeOnTable3());
    }



    @Test
    void simultaneousRetriesWithOneKeyCreateOneReservation() throws Exception {
        String key = newKey();
        List<BookingResult> results = runTogether(i -> service.create(key, request("19:30")));

        assertEquals(1, results.stream().filter(r -> !r.replayed()).count());
        assertEquals(1, results.stream().map(r -> r.reservation().id()).distinct().count());
        assertEquals(1, activeOnTable3());
    }

    @Test
    void simultaneousDinersOnOneSlotGetOneBooking() throws Exception {
        List<Object> outcomes = runTogetherCatching(i -> service.create(newKey(), request("19:30")));

        assertEquals(1, outcomes.stream().filter(o -> o instanceof BookingResult).count());
        assertEquals(THREADS - 1, outcomes.stream().filter(o -> o instanceof SlotUnavailableException).count());
        assertEquals(1, activeOnTable3());
    }



    @Test
    void bookingAt2300BlocksBookingAt2330() {
        service.create(newKey(), request("23:00"));
        assertThrows(SlotUnavailableException.class, () -> service.create(newKey(), request("23:30")));
    }

    @Test
    void lateBookingClashesWithOneJustAfterMidnightOnTheNextDay() {
        // Made through v1, which has no seating-hours rule.
        service.createLegacy(new ReservationRequest(3L, XMAS.plusDays(1), LocalTime.of(0, 30), 2,
                "Kofi Mensah", "0201234567"));
        assertThrows(SlotUnavailableException.class, () -> service.create(newKey(), request("23:30")));
    }

    @Test
    void backToBackBookingsDoNotClash() {
        service.create(newKey(), request("19:00"));
        assertDoesNotThrow(() -> service.create(newKey(), request("21:00")));
    }

    @Test
    void cancelledReservationFreesTheSlot() {
        BookingResult first = service.create(newKey(), request("19:30"));
        service.cancel(first.reservation().id());
        assertDoesNotThrow(() -> service.create(newKey(), request("19:30")));
    }

    @Test
    void storedEndTimeIsNotChangedBySettingsLater() {
        BookingResult created = service.create(newKey(), request("19:30"));
        assertEquals(XMAS.atTime(21, 30), created.reservation().endsAt());
    }



    @Test
    void cancellingTwiceRecordsOneEventAndPublishesOnce() {
        Long id = service.create(newKey(), request("19:30")).reservation().id();
        service.cancel(id);
        service.cancel(id);

        assertEquals(List.of(ReservationEventType.CREATED, ReservationEventType.CANCELLED),
                events.findByReservationId(id).stream().map(e -> e.type()).toList());
        assertEquals(1, published.stream().filter(e -> e instanceof ReservationCancelledEvent).count());
    }



    @Test
    void fingerprintIgnoresHowTheTimeWasWritten() {
        assertEquals(BookingService.fingerprint(request("19:30")), BookingService.fingerprint(request("19:30:00")));
    }

    @Test
    void fingerprintSeparatesValuesThatContainSeparators() {
        var a = new CreateReservationRequest(3L, XMAS, LocalTime.of(19, 30), 3, "Ama|0244", "000000000");
        var b = new CreateReservationRequest(3L, XMAS, LocalTime.of(19, 30), 3, "Ama", "0244|000000000");
        assertNotEquals(BookingService.fingerprint(a), BookingService.fingerprint(b));
    }

    @Test
    void availabilityLeavesOutATableBookedJustAfterMidnight() {
        service.createLegacy(new ReservationRequest(3L, XMAS.plusDays(1), LocalTime.of(0, 30), 2,
                "Kofi Mensah", "0201234567"));

        List<Long> free = service.availableTables(XMAS, LocalTime.of(23, 30), 3).stream()
                .map(t -> t.tableId()).toList();

        assertEquals(List.of(2L, 4L), free);
    }



    private List<BookingResult> runTogether(ThrowingTask task) throws Exception {
        List<BookingResult> results = new ArrayList<>();
        for (Object o : runTogetherCatching(task)) {
            if (o instanceof Throwable t) fail("Unexpected exception", t);
            results.add((BookingResult) o);
        }
        return results;
    }

    /** Starts THREADS calls at the same moment; returns each result or the exception it threw. */
    private List<Object> runTogetherCatching(ThrowingTask task) throws Exception {
        CountDownLatch ready = new CountDownLatch(THREADS);
        CountDownLatch go = new CountDownLatch(1);
        List<Object> outcomes = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
            List<Future<BookingResult>> futures = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                int n = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return task.run(n);
                }));
            }
            ready.await();
            go.countDown();
            for (Future<BookingResult> f : futures) {
                try {
                    outcomes.add(f.get(5, TimeUnit.SECONDS));
                } catch (ExecutionException e) {
                    outcomes.add(e.getCause());
                }
            }
        }
        return outcomes;
    }

    @FunctionalInterface
    private interface ThrowingTask {
        BookingResult run(int index) throws Exception;
    }
}