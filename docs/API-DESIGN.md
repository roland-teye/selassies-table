# Reserve-a-Table API — Design Note

Status: proposed for design check-in
Scope: the new reserve-a-table feature for Selassie's Table. The existing `/api/tables` and
`/api/reservations` endpoints are not changed.

## 1. Resource model

| Resource | Fields | Notes |
| --- | --- | --- |
| **Reservation** | `id`, `tableId`, `date`, `time`, `partySize`, `guestName`, `phone`, `status`, `createdAt` | `status` is `CONFIRMED` or `CANCELLED`. A reservation is never deleted through v2. |
| **ReservationEvent** | `type`, `at`, `idempotencyKey`, `detail` | Append-only history of one reservation (`CREATED`, `CANCELLED`). Never edited or removed. |
| **IdempotencyRecord** (internal, not exposed) | `key`, `fingerprint`, `reservationId`, `responseSnapshot`, `createdAt` | Remembers each successful create so a retry can be replayed. |

There is one reservation store. Reservations made through v1 and v2 live in the same place, because
the restaurant has one reservation book.

## 2. Endpoints

All new endpoints live under `/api/v2`. JSON in and out.

| Verb | URI | Success | Errors | Safe under retry? |
| --- | --- | --- | --- | --- |
| POST | `/api/v2/reservations` + header `Idempotency-Key` | **201 Created**, `Location: /api/v2/reservations/{id}` | 400, 404, 409, 422 | Yes, through the idempotency key |
| GET | `/api/v2/reservations/{id}` | **200 OK** | 404 | Yes (safe method) |
| POST | `/api/v2/reservations/{id}/cancellation` | **200 OK**, reservation with `status: CANCELLED` | 404 | Yes: cancelling an already-cancelled reservation returns 200 with the same state |
| GET | `/api/v2/reservations/{id}/history` | **200 OK**, list of events, oldest first | 404 | Yes (safe method) |

### Status codes and why

| Code | When | Why this code |
| --- | --- | --- |
| 201 | Reservation created, or a retry of a create is replayed | A new resource exists; `Location` tells the client where. A replay returns the same 201 so the client sees what it would have seen if the network had not failed. |
| 400 | Body fails Bean Validation, JSON is malformed, or `Idempotency-Key` is missing or not 8–64 characters | The request itself is malformed. Field-level detail goes in `fields`. |
| 404 | Unknown table on create; unknown reservation on get, cancel or history | The resource the request names does not exist. |
| 409 | The table already has an active reservation whose seating window overlaps the requested one | The request is valid but conflicts with the current state of the table. If that state changes (a cancellation), the same request could succeed. |
| 422 | Party size is larger than the table's seats; or an `Idempotency-Key` is reused with a different body | The request is well-formed and each field is valid, but it breaks a business rule. Retrying will never fix it, so it is not a 409. |

### Error shape

All errors use the existing `ApiError` shape, so v1 and v2 clients parse errors the same way:

```json
{
  "timestamp": "2026-12-15T10:15:30Z",
  "status": 409,
  "error": "Conflict",
  "message": "Table 3 is already reserved on 2026-12-24 between 19:00 and 21:00",
  "fields": {}
}
```

Spring's `ProblemDetail` (RFC 9457) was considered and not used: the existing tests and the booking
app depend on `fields`, so changing the shape would break them.

## 3. What happens when the same request arrives twice

The client generates a unique `Idempotency-Key` (a UUID is recommended) for each booking attempt and
sends the same key on every retry of that attempt.

| Situation | Response |
| --- | --- |
| Key not seen before | Normal processing. On success, the key is stored with a fingerprint of the request and a snapshot of the response. |
| Same key, same body | **201** with the stored response body and the same `Location`, plus header `Idempotent-Replayed: true`. Nothing new is created. |
| Same key, different body | **422**. The client reused a key for a different booking; replaying would return the wrong reservation. |
| Same key, two requests at the same moment | Creates are serialized. The second request waits, finds the stored key and is replayed. |
| Key missing | **400** with `fields.Idempotency-Key`. |
| First attempt failed (400, 404, 409, 422) | Nothing is stored. A retry with the same key is evaluated fresh, so if the slot has since been freed it can succeed. |

**Fingerprint:** SHA-256 of `tableId|date|time|partySize|guestName|phone`. It detects a changed body
without storing the whole payload.

**Retention:** keys are kept for 24 hours (configurable). Retries happen within seconds or minutes, so
24 hours covers them with a wide margin.

**Replay returns the original response.** If the reservation is cancelled after it was created, a
replay of the create still returns the original 201 snapshot. That is what the client would have
received the first time. The current state is always available from `GET /api/v2/reservations/{id}`.

### Exact state after a retry

```
1st request  POST /api/v2/reservations   Idempotency-Key: k1
             {tableId 3, 2026-12-24, 19:30, partySize 3, ...}
  → no record for k1 → take the create lock → table 3 exists, 3 <= 4 seats
  → no active overlapping reservation → save reservation #3 (CONFIRMED)
  → append event CREATED(k1) → store k1 → {fingerprint F, reservation 3, snapshot}
  → 201, Location /api/v2/reservations/3
  (response lost on the network)

2nd request  same key k1, same body
  → record for k1 found → fingerprint matches F
  → 201, stored snapshot, Location /api/v2/reservations/3, Idempotent-Replayed: true

State afterwards: 1 new reservation (#3), 1 CREATED event, 1 idempotency record.
```

## 4. Conflict rule

A reservation occupies its table for a seating window from `time` to `time + seatingDuration`.
`seatingDuration` will be 120 minutes by default and set in `application.properties`.

A new request conflicts when an **active** (`CONFIRMED`) reservation on the **same table and date**
has an overlapping window:

```
newStart < existingEnd  &&  existingStart < newEnd
```

Cancelled reservations never block a slot. A booking is assumed not to cross midnight.

The check and the save run under one lock in the service, so two different diners booking the same
slot at the same moment cannot both succeed: one gets 201, the other 409.

## 5. Compatibility with the existing API

- `/api/tables` and `/api/reservations` keep their URIs, verbs, status codes, bodies and error shape.
  The existing tests are unchanged and must pass.
- The new behaviour (required header, 409, 422, `status` field) is on `/api/v2` because adding it to v1
  would break current clients.
- v1 and v2 share one store: v2 reservations appear in `GET /api/reservations`, and the v2 conflict
  check counts reservations made through v1.
- **Known limitation:** `POST /api/reservations` (v1) still accepts double bookings, because changing it
  would break its contract. Plan: move the booking app to v2, mark v1 `POST` deprecated with a
  `Deprecation` header, then retire it.
- v1 `DELETE` still removes a reservation completely. Use v2 cancellation to keep history.

## 6. Ready for the waitlist

The waitlist can be added without redesigning this feature:

1. **Status is an enum.** New states, or a separate `WaitlistEntry` resource, are additions.
2. **The 409 body carries the requested slot.** The client can send the same booking details to a
   future `POST /api/v2/waitlist`.
3. **Cancelling publishes a `ReservationCancelledEvent`** through Spring's `ApplicationEventPublisher`.
   Nothing listens to it today. The waitlist will add a listener that offers the freed slot to the next
   diner, without changing the reservation service.
4. **The slot check is its own service method** (`isSlotFree`), which the waitlist can reuse to decide
   when a slot opens.
