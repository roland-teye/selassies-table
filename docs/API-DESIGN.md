# Reserve-a-Table API — Design Note

Scope: the new reserve-a-table feature for Selassie's Table. The existing `/api/tables` and
`/api/reservations` endpoints keep their URIs, verbs, status codes, bodies and error shape.

## 1. Resource model

| Resource | Fields | Notes |
| --- | --- | --- |
| **Reservation** | `id`, `tableId`, `date`, `time`, `endsAt`, `partySize`, `guestName`, `phone`, `status`, `createdAt` | `status` is `CONFIRMED` or `CANCELLED`. `endsAt` is fixed when the reservation is created or moved. No reservation is ever removed from the store. |
| **ReservationEvent** | `reservationId`, `type`, `at`, `channel`, `idempotencyKey`, `detail` | Append-only history (`CREATED`, `UPDATED`, `CANCELLED`). `channel` is `API_V1` or `API_V2`. Never edited or removed. |
| **IdempotencyRecord** (internal, not exposed) | `key`, `fingerprint`, `snapshot`, `createdAt` | Remembers each successful v2 create so a retry can be replayed. |

There is one reservation store and one service that writes to it. Reservations made through v1 and
v2 live in the same place, because the restaurant has one reservation book.

## 2. Endpoints

All new endpoints live under `/api/v2`. JSON in and out.

| Verb | URI | Success | Errors | Safe under retry? |
| --- | --- | --- | --- | --- |
| POST | `/api/v2/reservations` + header `Idempotency-Key` | **201 Created**, `Location: /api/v2/reservations/{id}` | 400, 409, 422 | Yes, through the idempotency key |
| GET | `/api/v2/reservations/{id}` | **200 OK** (confirmed or cancelled) | 404 | Yes (safe method) |
| POST | `/api/v2/reservations/{id}/cancellation` | **200 OK**, reservation with `status: CANCELLED` | 404 | Yes: cancelling an already-cancelled reservation returns 200 with the same state and adds no event |
| GET | `/api/v2/reservations/{id}/history` | **200 OK**, list of events, oldest first | 404 | Yes (safe method) |
| GET | `/api/v2/reservations?date=&status=` | **200 OK**, list in time order (all channels, including cancelled) | 400 | Yes (safe method) |

### Status codes and why

| Code | When | Why this code |
| --- | --- | --- |
| 201 | Reservation created, or a retry of a create is replayed | A new resource exists; `Location` tells the client where. A replay returns the same 201 so the client sees what it would have seen if the network had not failed. |
| 400 | Body fails Bean Validation; JSON is malformed; `Idempotency-Key` is missing or not a UUID | The request itself is malformed. Field-level detail goes in `fields`. |
| 404 | Unknown reservation **in the URI** (get, cancel, history) | The resource the URI names does not exist. |
| 409 | The table has an active reservation whose seating window overlaps the requested one | The request is valid but conflicts with the current state of the table. If that state changes (a cancellation), the same request could succeed. |
| 422 | `tableId` names no table; party larger than the table; start time in the past or outside seating hours; `Idempotency-Key` reused with a different body | The request is well-formed but breaks a rule about its content. The URI `/api/v2/reservations` exists, so 404 would be wrong for an unknown table in the body. Retrying will never fix it, so it is not a 409. |

v1 keeps its existing codes (for example, 404 for an unknown table on `POST /api/reservations`),
because the booking app and the existing tests depend on them.

### Error shape

All errors use the existing `ApiError` shape. A new optional `details` object carries structured
data; it is omitted when empty, so v1 error bodies are unchanged.

422 example:

```json
{
  "timestamp": "2026-12-16T10:15:30Z",
  "status": 422,
  "error": "Unprocessable Content",
  "message": "Reservation cannot be made",
  "fields": { "tableId": "table 99 does not exist" }
}
```

409 example (structured slot for the waitlist):

```json
{
  "timestamp": "2026-12-16T10:15:30Z",
  "status": 409,
  "error": "Conflict",
  "message": "Table 3 is already reserved for an overlapping time",
  "fields": {},
  "details": {
    "tableId": 3,
    "date": "2030-12-24",
    "time": "19:30",
    "partySize": 3
  }
}
```

## 3. What happens when the same request arrives twice

The client generates a new UUID as the `Idempotency-Key` for each booking attempt and sends the same
key on every retry of that attempt. The key must be a UUID (36 characters, any version, compared in
lower case). A random UUID has 122 random bits, so one diner cannot guess another diner's key and
replay their reservation.

| Situation | Response |
| --- | --- |
| Key not seen before | Normal processing. On success, the key is stored with a fingerprint of the request and a snapshot of the reservation. |
| Same key, same body | **201** with the stored snapshot and the same `Location`, plus header `Idempotent-Replayed: true`. Nothing new is created. |
| Same key, different body | **422** with `fields.Idempotency-Key`. The client reused a key for a different booking; replaying would return the wrong reservation. |
| Same key, two requests at the same moment | The key is looked up **inside** the booking lock. The first request creates; the second waits for the lock, then finds the stored key and is replayed. |
| Key missing or not a UUID | **400** with `fields.Idempotency-Key`. |
| First attempt failed (400, 409, 422) | Nothing is stored. A retry with the same key is evaluated fresh, so if the slot has since been freed it can succeed. |
| Key older than 24 hours | Treated as a new key. If the original reservation is still confirmed, the retry gets **409** against the diner's own booking. This is accepted: real retries happen within seconds or minutes. A client that resumes after 24 hours must look its reservation up, not retry. |

**Input normalisation.** Before fingerprinting, validating rules or storing, the service trims leading
and trailing whitespace from `guestName` and `phone`. Nothing else is changed (no case folding). The
stored value and the fingerprinted value are therefore always the same.

**Fingerprint.** SHA-256 of a canonical JSON form of the normalised request, built from the parsed
values, with keys in alphabetical order, no whitespace, and ISO-8601 dates and times:

```json
{"date":"2030-12-24","guestName":"Yaa Boateng","partySize":3,"phone":"0209988776","tableId":3,"time":"19:30"}
```

Building it from parsed values means `"19:30"` and `"19:30:00"` give the same fingerprint, and JSON
escaping means a `|` or `"` in a name cannot make two different bodies collide.

**Retention and purging.** Keys are kept for 24 hours (configurable). Expired keys are purged in two
ways: a lookup that finds an expired key deletes it and treats the key as new, and a scheduled job
removes all expired keys every hour so the store cannot grow without limit. The store is in memory,
so a restart clears keys and reservations together and they never disagree.

**Replay returns the original response.** If the reservation is cancelled after it was created, a
replay of the create still returns the original 201 snapshot: that is what the client would have
received the first time. The current state is always available from `GET /api/v2/reservations/{id}`.

### Exact state after two simultaneous retries

Two copies of the same request (key `k1`, same body) arrive at the same moment, A and B.

```
A: fingerprint body → F                     B: fingerprint body → F
A: takes the booking lock                   B: waits for the lock
A: look up k1 → none
A: table 3 exists, party 3 <= 4 seats, 19:30 is in the future and within seating hours
A: no active reservation on table 3 overlaps 19:30–21:30 → save #3 (CONFIRMED, endsAt 21:30)
A: append event CREATED(#3, API_V2, k1)
A: store k1 → {fingerprint F, snapshot #3}
A: releases the lock → 201, Location /api/v2/reservations/3
                                            B: takes the lock
                                            B: look up k1 → found, fingerprint F matches
                                            B: releases the lock → 201, stored snapshot,
                                               Location /api/v2/reservations/3,
                                               Idempotent-Replayed: true

State afterwards: 1 new reservation (#3), 1 CREATED event, 1 idempotency record.
```

## 4. Conflict and time rules

**Seating window.** A reservation occupies its table from `date + time` to `endsAt`. `endsAt` is
calculated as start + `seatingDuration` (120 minutes by default, in `application.properties`) when
the reservation is created or moved, and then stored. Changing the setting later does not change
existing bookings.

**Overlap.** A request conflicts when an **active** (`CONFIRMED`) reservation on the **same table**
overlaps it. Start and end are compared as full date-times (`LocalDateTime`), never as times of day:

```
newStart < existingEnd  &&  existingStart < newEnd
```

So a 23:00 booking runs to 01:00 the next day, and 23:00 and 23:30 on the same table clash. The
repository looks up active reservations on the table from the day before to the day after the
requested date, so a window that crosses midnight is compared with bookings on both dates.
Cancelled reservations never block a slot.

**Past and seating hours.** Rules apply in the restaurant's time zone (`Africa/Accra`, configurable).
The start must be later than now, and between the first and last seating times (12:00 and 23:30 by
default, configurable). Anything else is **422** with the error on `fields.time` (or `fields.date`
for a past date). A seating that starts at 23:30 may end after midnight; the overlap rule above
handles it.

**Concurrency.** Every write to reservations, from v1 or v2, runs inside one booking lock in the
service: look up the key, check the slot, save, append the event, store the key. Two different diners
booking the same slot at the same moment cannot both succeed: one gets 201, the other 409.

## 5. Compatibility with the existing API

v1 keeps its contract but its writes now go through the same booking service and lock, so history is
complete whichever API is used.

| v1 call | Behaviour seen by the client | What happens inside |
| --- | --- | --- |
| `GET /api/reservations` (and `?date=`) | Unchanged list format | Cancelled reservations are hidden. |
| `GET /api/reservations/{id}` | 200, or 404 | 404 if the reservation does not exist **or is cancelled**. |
| `POST /api/reservations` | Unchanged: 201 + Location, 404 for an unknown table, 400 for invalid input | Runs under the lock, stores `endsAt`, appends `CREATED` (channel `API_V1`, no key). No conflict check, so v1 can still double-book (see limitation). |
| `PUT /api/reservations/{id}` | Unchanged: 200, or 404 | 404 for a cancelled reservation, as for a deleted one today. Otherwise updates, recalculates `endsAt`, appends `UPDATED` with old and new table, date, time and party size. |
| `DELETE /api/reservations/{id}` | Unchanged: 204, then 404 on GET | **Soft cancel**: status becomes `CANCELLED`, `CANCELLED` event appended (channel `API_V1`), nothing removed. A second DELETE returns 404, as today. |

Malformed JSON and wrongly-typed path or query values now return the documented ApiError body on all endpoints. The status (400) is unchanged; before, these returned Spring Boot's default error body.

The two seed reservations existed before history was recorded, so they have no `CREATED` event.

**Known limitation:** `POST` and `PUT` on v1 still accept overlapping bookings, because a new 409
would break v1's contract. Plan: move the booking app to v2, mark the v1 write endpoints deprecated
with a `Deprecation` header, then retire them.

## 6. Ready for the waitlist

The waitlist can be added without redesigning this feature:

1. **Status is an enum.** New states, or a separate `WaitlistEntry` resource, are additions.
2. **The 409 body carries the requested slot as structured fields** (`details.tableId`, `date`,
   `time`, `partySize`). The client can send them straight to a future `POST /api/v2/waitlist`.
3. **Every cancellation (v1 or v2) publishes a `ReservationCancelledEvent`** after the cancellation is
   saved and the lock is released. Nothing listens to it today. The waitlist will add a listener that
   offers the freed slot to the next diner, without changing the reservation service.
4. **A failing listener cannot break a cancellation.** Listeners will run asynchronously (`@Async`), so the
   cancellation is already saved and its response already decided; a listener error is logged and does
   not reach the client. In production, an outbox table would make sure an event is not lost if the
   process stops between saving and publishing.
5. **The slot check is its own service method** (`isSlotFree`), which the waitlist can reuse to decide
   when a slot opens.

## 7. How this will be proven

| Test | Expected |
| --- | --- |
| The 13 existing v1 tests | All pass, unchanged |
| Create with a new key | 201, `Location`, `status: CONFIRMED`, one `CREATED` event |
| Same key and body sent twice | Same id both times, second has `Idempotent-Replayed: true`, one reservation in the store |
| Two threads, same key, same moment | One creates, the other is replayed, one reservation |
| Two threads, different keys, same slot | Exactly one 201 and one 409 |
| Same key, different body | 422 on `fields.Idempotency-Key` |
| 23:00 booked, then 23:30 on the same table | 409 |
| Unknown table, party too large, past time, outside seating hours | 422 with the right field |
| Missing key, non-UUID key, invalid body | 400 with field detail |
| Cancel twice | 200 both times, one `CANCELLED` event, slot can be booked again |
| v1 DELETE | 204, v1 GET 404, v2 GET shows `CANCELLED`, history has the event |
| v1 PUT | 200, history has `UPDATED` with old and new values |
| Expired key | Treated as new |

## Changes since review

| Review point | Change |
| --- | --- |
| 1. Midnight | Overlap compared as `LocalDateTime`; lookup spans the day before and after (§4). |
| 2. Key lookup and the lock | Key is looked up inside the lock; two-simultaneous-retries walkthrough added (§3). |
| 3. v1 and history | v1 writes go through the same service and lock; v1 `DELETE` is a soft cancel; `CREATED`/`UPDATED`/`CANCELLED` events for v1 with a `channel` field (§5). |
| 4. Cancelled reservations in v1 | v1 GET hides them; v1 PUT and DELETE return 404 for them (§5). |
| 5. Unknown table | 422 on `fields.tableId` in v2; v1 keeps 404 (§2). |
| 6. Fingerprint | Canonical JSON of parsed values; trimming rule stated (§3). |
| End time | `endsAt` stored at create or move (§1, §4). |
| Expiry | Behaviour after 24 hours and purging stated (§3). |
| Key format | Must be a UUID (§3). |
| Waitlist | Structured `details` on 409; listeners run asynchronously so they cannot break a cancellation (§2, §6). |
| Past and opening hours | 422 for past start or outside seating hours, in the restaurant's time zone (§4). |
| Proof | Test list added (§7). |

## 8. Improvement: availability search

GET /api/v2/availability?date=2030-12-24&time=19:30&partySize=3

Returns every table that seats the party and has no active reservation overlapping the seating
window, smallest suitable table first (ties by id). Each entry includes when the seating would end.

| Case | Response |
| --- | --- |
| Tables free | 200, list |
| Nothing free or nothing big enough | 200, empty list |
| Parameter missing or wrongly formatted | 400, `fields.<parameter>` |
| Time in the past or outside seating hours | 422, `fields.date` / `fields.time` (same rule as booking) |

**Why:** today a diner learns a table is taken only by trying to book it and getting a 409. Showing
only bookable tables means fewer failed bookings and fewer diners giving up. Listing the smallest
suitable table first keeps large tables free for large parties, so more covers are seated.

**Consistency with booking:** availability uses the same `isSlotFree` check and the same time rules
as `POST /api/v2/reservations`, so a table that is listed would be accepted at that moment.

**Snapshot, not a hold:** availability takes no lock and reserves nothing. Another diner can book a
listed table a moment later; the booking then returns 409. Holding tables would need expiry and
clean-up, which is not worth it at this booking rate.