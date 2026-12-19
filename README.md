# RouteWeave
A Java 21 / Spring Boot prototype for finding a seat across an intercity bus journey.

## Run locally
With JDK 21 and Maven 3.9 installed, run `mvn test` and then `mvn spring-boot:run`.
Open http://127.0.0.1:8080. No API keys or database needed.

## Try Sam's journey
1. Search Sambhajinagar to Pune. Both seats on RW101 are occupied from Ahilyanagar onward.
2. Take RW101 at 07:00, arrive at 09:00 and switch to RW202 at 09:30. Reach Pune at 12:30.
3. Hold both legs. Repeat the search in another tab to see the second seat. Confirm in the original tab or let five minutes pass to release the hold.
4. Restart the server to restore the sample inventory.

## API
- GET /api/routes?from=Sambhajinagar&to=Pune returns arrays of legs sorted by arrival. Each option uses the first available seat per bus.
- POST /api/holds with one returned array as JSON. The server recalculates options and rejects stale itineraries with HTTP 409.
- POST /api/holds/{id}/confirm confirms a live hold. Repeating confirmation returns the same booking.

## Design and limits
Stop intervals include boarding and exclude alighting. A passenger leaving at stop 1 frees that seat for a passenger boarding at 1. Search tries direct trips and one change with at least 15 minutes between buses. Only same-day sample trips are supported.

A synchronized planner rechecks and holds all legs together within one JVM. Expiry is checked on access. Restarting clears bookings. This local demo has no authentication, payment processing, real operator feed or AI.

## Next steps
Persist trips and bookings with JPA and PostgreSQL. Use a transaction for both legs and a [range exclusion constraint](https://www.postgresql.org/docs/current/rangetypes.html#RANGETYPES-CONSTRAINT) on active seat allocations to handle concurrent writers across instances. Release expired allocations transactionally. Test against real PostgreSQL before enabling multiple instances.

Later, add retrieval over operator policies with source citations. Keep availability and confirmation in Java.
