# Selassie's Table: Reservations API

A layered Spring Boot API (controller, service, repository) for Selassie's Table. It lists tables and
manages reservations. This version adds a **retry-safe reserve-a-table feature** under `/api/v2`,
keeps a full history of every reservation, and leaves the original `/api/tables` and
`/api/reservations` endpoints working exactly as the booking app expects.

## Documents

| Document | What it covers |
| --- | --- |
| [docs/API-DESIGN.md](docs/API-DESIGN.md) | Resource model, URIs, verbs, status codes, retry behaviour, conflict rules, v1 compatibility, waitlist readiness (revised after design review) |
| [docs/DESIGN-RATIONALE.md](docs/DESIGN-RATIONALE.md) | Why the retry-safety mechanism and status codes were chosen, how the waitlist fits, the improvement beyond the brief |
| [docs/TESTING.md](docs/TESTING.md) | What the tests cover and what they do not |

## Requirements

- JDK 21
- Maven 3.9 or later

No database or other service is needed; data is held in memory and reset on every start.

## Running

```bash
mvn spring-boot:run      # API on http://localhost:8080
mvn test                 # all tests
```

- Swagger UI: http://localhost:8080/swagger-ui.html
- OpenAPI JSON: http://localhost:8080/v3/api-docs

## Endpoints

### New (v2)

| Method | Path | What it does |
| --- | --- | --- |
| POST | `/api/v2/reservations` | Reserve a table. Requires an `Idempotency-Key` header (UUID). A retry with the same key and body returns the original `201` with `Idempotent-Replayed: true` and creates nothing new. |
| GET | `/api/v2/reservations` | List reservations, optional query parameters for date and status |
| GET | `/api/v2/reservations/{id}` | Fetch a reservation, including cancelled ones |
| POST | `/api/v2/reservations/{id}/cancellation` | Cancel a reservation; it is kept, marked `CANCELLED`. Safe to repeat. |
| GET | `/api/v2/reservations/{id}/history` | Every change to the reservation, oldest first, from v1 and v2 |
| GET | `/api/v2/availability?date=&time=&partySize=` | Tables free for that seating and big enough for the party, smallest first |

Status codes: `201` created, or replayed with `Idempotent-Replayed: true`, `400` invalid input or key, `404` unknown reservation in the
URI, `409` slot already taken (with the requested slot in `details`), `422` request breaks a booking
rule (unknown table, party too big, past time, outside seating hours, key reused with a different body).

### Original (v1, unchanged contract)

| Method | Path | What it does |
| --- | --- | --- |
| GET | `/api/tables` | List the tables |
| GET | `/api/tables/{id}` | Fetch one table |
| POST | `/api/tables` | Add a table |
| PUT | `/api/tables/{id}` | Change a table |
| DELETE | `/api/tables/{id}` | Remove a table |
| GET | `/api/reservations` | List reservations (optional `?date=YYYY-MM-DD`) |
| GET | `/api/reservations/{id}` | Fetch one reservation |
| POST | `/api/reservations` | Make a reservation |
| PUT | `/api/reservations/{id}` | Change a reservation |
| DELETE | `/api/reservations/{id}` | Cancel a reservation |

The v1 URIs, status codes and bodies are unchanged and the original 13 tests still pass. Internally,
v1 writes now go through the same service as v2, so they are recorded in the history; a v1 `DELETE`
cancels the reservation instead of erasing it, and cancelled reservations are hidden from v1. The v1
OpenAPI description is as it was in the starter; v2 is documented in full, error shapes included.

## Configuration

All settings are in `src/main/resources/application.properties`.

| Property | Default | Meaning |
| --- | --- | --- |
| `selassies.reservations.seating-duration` | `120m` | How long a reservation holds its table. Stored on each reservation when made, so changing it does not affect existing bookings. |
| `selassies.reservations.idempotency-ttl` | `24h` | How long an `Idempotency-Key` is remembered |
| `selassies.reservations.restaurant-zone` | `Africa/Accra` | Time zone used for "in the past" and seating hours |
| `selassies.reservations.first-seating` | `12:00` | Earliest start time for a v2 booking |
| `selassies.reservations.last-seating` | `23:30` | Latest start time for a v2 booking |

## Project layout

```
src/main/java/com/selassies/table
├── config/       settings, Clock bean, OpenAPI info
├── controller/   HTTP only: v1 controllers, BookingController, AvailabilityController
├── dto/          request and response records with Bean Validation
├── event/        ReservationCancelledEvent (for the future waitlist)
├── exception/    business exceptions; no HTTP knowledge
├── model/        Reservation, ReservationEvent, IdempotencyRecord, enums
├── repository/   in-memory stores
├── service/      BookingService (all booking rules and the lock), v1 ReservationService, TableService
└── web/          GlobalExceptionHandler: exceptions to status codes and ApiError
```

## Known limitations

- **One instance only.** Retry safety and conflict detection rely on a lock inside the application.
  Running several instances would need the same guarantees from a database.
- **In memory.** A restart clears reservations, history and idempotency keys together.
- **v1 can still double-book.** Adding a 409 to v1 would break its contract; the plan is to move the
  booking app to v2 and then deprecate the v1 write endpoints.
- **Keys expire after 24 hours.** A retry after that is treated as a new booking and gets a 409 against
  the diner's own reservation.
- **No authentication or authorisation.** Any caller can list reservations, including guest names and
  phone numbers, as the v1 API already allowed. The API is meant to run behind the restaurant's own
  gateway; adding authentication (staff vs diner roles) is the first step before exposing it publicly.
- **v1 accepts any non-blank phone number.** v2 validates the format; tightening v1 would reject
  requests the current booking app may already send, so it is left as it was.
  