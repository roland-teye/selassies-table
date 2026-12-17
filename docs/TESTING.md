# Test note

Run everything with `mvn test`.

| Suite | Kind | Count | What it proves |
| --- | --- | --- | --- |
| `ReservationApiTest`, `TableApiTest` | HTTP (existing, unchanged) | 13 | The v1 contract still holds after v1 writes were moved into the booking service. |
| `BookingApiTest` | HTTP (MockMvc, full Spring context) | 24 | Every v2 status code, header and error shape in the design note; v1 and v2 seeing one store. |
| `AvailabilityApiTest` | HTTP (MockMvc, full Spring context) | 8 | Tables that fit, smallest first; leaves out overlapping bookings; lists a table again after its booking is cancelled. |
| `BookingServiceTest` | Unit (no Spring, controllable clock) | 16 | Retry safety, concurrency, the conflict and time rules, cancellation, fingerprint. |
| `IdempotencyRepositoryTest` | Unit | 2 | Keys are never overwritten; expired keys are purged. |

## Covered

- Happy path: create, get, cancel, history.
- Retry safety: same key twice (sequential and 8 threads at once) creates one reservation; a reused key
  with a different body is 422; key case does not matter; a replay returns the original response after
  a cancellation; an expired key is treated as new.
- Concurrency between diners: 8 threads, different keys, same slot → exactly one booking.
- Every error path: 400 (missing key, non-UUID key, invalid body, malformed JSON), 404 (get, cancel,
  history), 409 (with slot details), 422 (unknown table, party too large, past date, outside seating hours,
  reused key).
- Time rules: 23:00 vs 23:30, a late booking vs one after midnight on the next day, back-to-back bookings.
- v1 interplay: soft DELETE, UPDATED event for PUT, v2 bookings listed by v1.
-List reservations with optional query parameters filter for date and status
-Available tables for booking a reservation with required query parameters for date, time and party size

## Not covered, and why

- **Concurrency is shown, not proven.** The threaded tests make a race very likely if the lock is missing
  (they fail when it is removed), but thread scheduling is not deterministic, so passing tests cannot
  prove a race is impossible. The guarantee comes from the design: every write runs inside one lock.
- **More than one application instance.** The lock is per JVM. A second instance would need database
  constraints; there is no database here, so this is not tested.
- **Real network failures.** Retries are simulated by sending the same request again, not by dropping
  connections.
- **Restarts.** Storage is in memory; nothing survives a restart, so there is nothing to test.
- **The hourly purge job's schedule.** The purge logic is tested (`IdempotencyRepositoryTest`); that
  Spring runs it every hour is not.
- **Cancellation listeners.** None exist yet (the waitlist will add them); the test only checks that the
  event is published once.
- **v1 double-booking.** v1 still allows it by design (see design note §5); no test asserts it either way.
- **Load and performance.** Not measured. One lock is enough for one restaurant's booking rate.