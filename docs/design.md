# Design notes

## Scope

Routes are same-day, fictional, scheduled intercity bus services. A trip has an ordered list of stops and a small, fixed seat inventory. The timetable is intentionally kept in Java for this version. The system searches direct itineraries, one seat swap on the same bus, and one bus transfer. It does not attempt unrestricted pathfinding, overnight services or live operator integration.

## Availability
A passenger boards at stop index a and leaves at index b. A seat reservation covers the half-open interval [a,b). Two reservations conflict if they are on the same trip and seat, and a < other.b and other.a < b.

Instead of storing a single available flag for a seat, the database stores one row per occupied elementary segment. For example, a Pune–Nagpur booking through Sambhajinagar occupies segment 0 and segment 1. A passenger leaving in Sambhajinagar frees the seat for the next passenger at that stop.

Search loads currently occupied segments into a set, then evaluates the timetable. The first available seat per leg is returned, with options sorted by arrival time, then fare, then number of legs. An option is just a snapshot; it is not a reservation.

## Transaction boundary

1. Map the client leg IDs to actual timetable data and verify that the legs connect.
2. Lock the requested trip_seat rows in sorted identity order using JPA pessimistic write locks.
3. Deactivate expired allocations on those seats, then recheck availability.
4. Insert the hold, booking legs and all active elementary-segment rows in a single transaction. A unique partial index on active allocations rejects conflicting writers even if the application check is bypassed.
5. Confirm only a live hold belonging to the authenticated passenger. Confirmation locks the booking and its seats; repeated confirmation returns the existing reservation.

Hold expiry is enforced when searching, confirming and allocating. Expired allocations are lazily deactivated when their seats are next booked; `BookingLifecycle` also scans overdue holds every 60 seconds by default, using a database-backed ShedLock. The scheduler locks each booking and its seats, rechecks expiry, and marks the hold EXPIRED while deactivating its allocations. A hold expires after five minutes by default and cannot be confirmed after the deadline. Confirmation creates one simulated payment ledger entry per booking. An actual payment integration would need webhook authentication, a provider-level idempotency key and recovery of ambiguous payment outcomes.

## Storage

```mermaid
erDiagram
    ACCOUNT ||--o{ BOOKING : owns_logically
    BOOKING ||--|{ BOOKING_LEG : contains
    BOOKING ||--|{ SEAT_ALLOCATION : reserves
    TRIP_SEAT ||--o{ SEAT_ALLOCATION : allocated_to
    BOOKING ||--o| PAYMENT_ATTEMPT : records
    BOOKING ||--o{ BOOKING_NOTIFICATION : emits
    ACCOUNT ||--o{ REFRESH_TOKEN : owns
    POLICY_CHUNK {
        string id PK
        string operator_id
        string version
        string section
        text content
        vector embedding
    }
```

The booking owner is an email subject from a verified JWT. Seed demo reservations use a fictional owner, so this relationship is not a physical foreign key. A future operator-managed timetable would introduce trip, stop, schedule and vehicle entities.

## Assistant boundary

The assistant may interpret a question and query the same read-only search service. It cannot create holds, confirm bookings or modify prices. Sample policy documents are represented as individually sourced sections in a Flyway migration.

The optional AI profile embeds the current operator/version's missing sections using the configured embedding model. Retrieval filters that corpus before ranking by cosine similarity in pgvector. The prompt includes matching excerpts and the deterministic route output. The response exposes source IDs and exact retrieved text. If the provider is absent or unavailable, the endpoint returns keyword-matched excerpts or an explicit no-evidence response. The old policy edition is retained for a metadata-filter test.

Embedding generation is lazy and synchronous in this small demo. A production ingestion pipeline would add file upload, chunking, model versioning, deduplication, asynchronous processing, observability, cost and rate limits, stronger isolation and retrieval quality evaluation. The generated answer is not a reservation or a guarantee.
