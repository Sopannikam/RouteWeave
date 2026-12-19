# Backend reliability update

## Reservation lifecycle
A hold is atomic across all itinerary legs and expires after five minutes by default (`HOLD_SECONDS`). A scheduler selects overdue holds and uses ShedLock to avoid overlapping scans across app instances. Each expiry locks the booking first and then seat rows in sorted order, rechecks state and releases allocations in one transaction. Search treats overdue holds as unavailable to confirm but available for a new hold even before the cleanup runs.

Confirmation records one simulated payment per booking ID. Repeated confirmation of the same booking returns its current state; the unique ledger key protects against duplicate simulated payments. No external payment provider is configured, so external-payment retry behavior is intentionally not implemented.

After commit, reservation events update metrics and advance the Redis cache generation. An async listener writes confirmation and expiry records into an in-app notification inbox. The bounded executor provides backpressure; this is not an email delivery service or a durable outbox.

## Reliability and security
- Redis is optional. Route search uses a 45-second cache; a generation key invalidates browsing results after inventory changes. Redis errors fall back to PostgreSQL. Checkout never relies on Redis.
- The AI assistant uses separate Resilience4j breakers for chat and embeddings, bounded workers, a request deadline, and keyword policy fallback. AI streaming uses SSE with a POST request, consumed through Fetch in React. A stream failure replaces partial output with grounded fallback evidence.
- Access JWTs expire in 15 minutes. Refresh tokens are random, stored as SHA-256 hashes, rotate on use, and expire after seven days. Logout revokes a refresh token, not an already issued access token. JWTs are in browser memory.
- Bucket4j limits sensitive requests per IP and process; this is a local demo limiter, not distributed abuse protection. The app does not trust arbitrary forwarded headers.
- New accounts are USER. An administrator can be provisioned explicitly with SQL (`update account set role='ADMIN' where email='you@example.com';`) then sign in again. Admins can view booking counts and Actuator metrics; the fictional timetable remains fixed.
- OpenAPI is available at /swagger-ui.html. Route search and booking history accept page and size. Error responses include a code, timestamp and correlation ID. Health is public; administrative metrics are protected with ROLE_ADMIN.

## Verification
Run `mvn verify`. Booking integration tests start native PostgreSQL without Docker and apply the actual booking migrations; the pgvector policy integration test still needs Docker. The booking suite sends 100 competing transactions against the same two-leg itinerary, checks one winner, 99 conflicts and exactly two allocations. It also checks persisted expiry, rollback on an unavailable second leg and the simulated payment ledger. These assertions passed in the [verified CI run](https://github.com/Sopannikam/RouteWeave/actions/runs/50504266201), along with the planner and policy tests (eight total, zero skipped). This is a service-level integration test; the k6 HTTP script and production throughput remain unmeasured.

Use `docker compose --profile app up --build` to start the website, PostgreSQL/pgvector and Redis. To manually inspect a representative query plan, run:

```sql
EXPLAIN (ANALYZE, BUFFERS)
SELECT count(*) FROM seat_allocation
WHERE seat_id='RW101:1' AND active AND segment_no >= 0 AND segment_no < 1;
```

For an optional local HTTP stress test, start the app against a fresh demo database with `ROUTEWEAVE_RATE_LIMIT_BOOKING_PER_MINUTE=150`, sign in, then run `k6 run -e TOKEN=<access-jwt> scripts/concurrency.js`. Do not run it against a shared environment. This script is not a published performance result.

The seed inventory is tiny; a sequential scan may be cheaper than an index. Do not infer a production performance improvement without representative data and a measured run.
