# Design rationale

## 1. Keeping the create action safe under retry

The owner's main worry is a diner's app timing out, retrying, and leaving the restaurant with two
reservations. I considered three ways to prevent that.

| Option | Why not, or why |
| --- | --- |
| Detect duplicates by table, date and time | Cannot tell a retry from a different diner asking for the same slot. The first should get its original 201, the second a 409. The fields describe the slot, not the attempt. |
| Client-chosen id with `PUT /reservations/{id}` | Idempotent by definition, but lets clients choose the restaurant's ids and changes how the booking app creates reservations. |
| **`Idempotency-Key` header on `POST`** (chosen) | Gives each booking attempt its own identity. It is the pattern used by payment APIs such as Stripe and is being standardised by the IETF (draft "The Idempotency-Key HTTP Header Field"). |

The details are what make it correct, not the header itself:

- **The key is looked up inside the same lock as the slot check and the save.** If it were looked up
  first, two simultaneous retries could both find nothing; the second would then hit the first's
  booking and get a 409 against itself. Inside the lock, the second waits, finds the stored key and is
  replayed. (This was caught in design review.)
- **A fingerprint of the request is stored with the key.** Same key, same body: replay. Same key,
  different body: 422, because replaying would return the wrong reservation. The fingerprint is
  SHA-256 of canonical JSON built from parsed values, so `19:30` and `19:30:00` match and no character
  in a name can make two bodies collide.
- **A replay returns the original response,** stored as an immutable snapshot, even if the reservation
  was cancelled since. That is what "the response you missed" means.
- **Only successes are remembered.** A 409 is not stored, so a retry after a cancellation is judged
  afresh and can succeed.
- **Keys must be UUIDs** so they cannot be guessed, and expire after 24 hours so the store does not grow
  forever. After expiry a retry is treated as new; real retries happen within seconds.

The same lock prevents the other race in the brief: two different diners booking one slot at the same
moment. The check and the save happen as one step, so exactly one gets 201 and the other 409.

A lock in the application is the simplest correct answer for one instance and one restaurant's booking
rate. With several instances I would move both guarantees into the database: a unique constraint on the
key, and a row lock or exclusion constraint on the table's time range.

## 2. Status codes

Each code tells the client what to do next, which is why the distinctions matter.

| Code | Meaning for the client |
| --- | --- |
| **201** + `Location` | A reservation exists, here is where. Also returned for a replay, so a retry looks exactly like the original success; `Idempotent-Replayed: true` lets a client tell them apart if it cares. |
| **400** | Fix the request format (missing field, malformed JSON, missing or non-UUID key). `fields` says which. |
| **404** | The reservation named in the URI does not exist. Used only for URIs. |
| **409** | Valid request, but the table is taken at that time. The situation can change (a cancellation), so the same request might succeed later. `details` carries the requested slot, ready for the waitlist. |
| **422** | Valid request that breaks a booking rule: unknown table, party bigger than the table, a time in the past or outside seating hours, a reused key. Retrying cannot fix it. |

The two judgement calls:

- **Unknown table on create is 422, not 404.** The URI `/api/v2/reservations` exists; the problem is a
  value inside the body. 404 would wrongly suggest the endpoint is missing. v1 keeps its 404 because
  its clients depend on it.
- **Party too large is 422, not 409.** Nothing about the table's current state conflicts; a four-seat
  table will never hold six. 409 is kept for conflicts that can change.

Cancellation is `POST /reservations/{id}/cancellation`, not `DELETE`, because the owner wants
reservations kept. `DELETE` would promise that a later `GET` returns 404. Cancelling twice returns 200
with the same state and adds no history entry, so a retried cancel is harmless too.

## 3. Not breaking what already works

- **New behaviour lives under `/api/v2`.** A required header, a 409 and a `status` field would each break
  the current app if added to v1.
- **v1 keeps its contract but shares the store and the service.** The restaurant has one reservation
  book, so v2's conflict check counts v1 bookings and v1 lists v2 bookings. v1 writes now take the same
  lock and add history entries; v1 `DELETE` became a cancellation that still returns 204 and then 404.
  The v1 controllers did not change, and the 13 original tests pass unchanged; that is the proof.
- **The error shape was extended, not replaced.** `details` is a new optional field that is left out
  unless used, so v1 error bodies are byte-for-byte the same.
- **Stated limitation:** v1 can still double-book. Fixing it would change v1's contract; the right fix
  is moving the app to v2.

## 4. History that is never lost

Reservations are never removed, from either version. Every change is appended to an event list with
its time (an `Instant`, so it is unambiguous), the channel (`API_V1` or `API_V2`), the idempotency key
for v2 creates, and what changed. The repository offers only append and read, so there is no code path
that can lose history. A disputed booking reads like: *created 18:02 through v2 with key …, moved from
table 2 to table 3 at 18:20 through v1, cancelled at 18:40 through v2.*

Each reservation's end time is stored when it is made, so changing the seating duration later does not
change past bookings.

## 5. Absorbing the waitlist without a rewrite

The owner wants to add a waitlist without redesigning reservations. The design already contains its
hooks:

| Waitlist needs | Already there |
| --- | --- |
| Know what slot a diner wanted | The 409 body carries `tableId`, `date`, `time` and `partySize` as structured data. The app can post them straight to a waitlist endpoint. |
| Know when a table frees up | Every cancellation, v1 or v2, publishes `ReservationCancelledEvent` after it is saved and the lock is released. Nothing listens yet. |
| Decide whether a slot is now free | `isSlotFree` is a public service method; availability already reuses it. |
| New states | Status is an enum, and `isActive()` is the only place that decides what holds a table. |
| Not break cancellation | Listeners will run asynchronously (`@EnableAsync` is on), so a failing waitlist listener cannot turn a successful cancellation into an error. |

Adding the waitlist would be **new code only**: a `WaitlistEntry` model and repository,
`POST /api/v2/waitlist`, and a listener for `ReservationCancelledEvent` that checks `isSlotFree` and
offers the slot to the next diner, booking it through the existing `create` path with its own key.
`BookingService`, the reservation endpoints and their tests would not change. If the waitlist needs an
"offered" state that holds a table, it is one new enum value and one line in `isActive()`.

In production I would add an outbox table so a cancellation event is not lost if the process stops
between saving and publishing.

## 6. Improvement beyond the brief: availability search

`GET /api/v2/availability?date=&time=&partySize=` lists the tables that are free for the whole seating
window and seat the party, smallest first.

**Why it matters to the business:** with only the booking endpoint, a diner finds out a table is taken
by being refused. Showing only bookable tables means fewer failed attempts and fewer diners giving up.
Offering the smallest suitable table first keeps larger tables free for larger parties, so more people
are seated on a busy night.

**Why it is safe to add:** it reuses the booking rules exactly (seating hours, past times, party size,
the midnight-aware overlap check), so the two endpoints cannot disagree; a test books every listed
table to prove it. It is a read-only `GET`, so it can be cached and retried freely. It is a snapshot,
not a hold: a listed table can still be taken a moment later, and the 409 remains the final safeguard.

## 7. What I would do next

- Move the booking rules (`checkBookable`, `isSlotFree`, party size) into a `BookingRules` class once the
  waitlist becomes their third user.
- Persist to a database with the constraints described in section 1.
- Mark the v1 write endpoints deprecated.
- Document v1's error responses in OpenAPI, which the starter did not do.
