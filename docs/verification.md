# Verification

[Build and test workflow](../.github/workflows/ci.yml) · [GitHub Actions runs](https://github.com/Sopannikam/RouteWeave/actions/workflows/ci.yml)

## Automated tests

Run `mvn verify` with JDK 21. The planner tests are pure Java. Booking integration tests use embedded native PostgreSQL with the actual booking migrations; the policy integration test uses a pgvector PostgreSQL container and needs Docker.

| Test suite | Scenario |
| --- | --- |
| [PlannerTest](../src/test/java/weave/PlannerTest.java) | Bus transfer when downstream seats are full; same-bus seat change; non-overlapping endpoints; direct journey and invalid-input checks |
| [BookingIntegrationTest](../src/test/java/weave/BookingIntegrationTest.java) | 100 concurrent service-level attempts on the same two-leg itinerary; persisted expiry and repeat confirmation; unavailable second leg rolls back the first |
| [PolicyIntegrationTest](../src/test/java/weave/PolicyIntegrationTest.java) | Active policy-version filtering, offline keyword retrieval, no-evidence result, offline assistant HTTP and fallback SSE regression tests |

The [21 December 2026 CI run](https://github.com/Sopannikam/RouteWeave/actions/runs/50831318757) passed all 10 tests with zero failures, errors or skips; the React production build and Docker Compose smoke test also passed. The concurrency test asserted:

| Check | Observed in the test |
| --- | ---: |
| Transactions attempting the same itinerary | 100 |
| Successful holds | 1 |
| Clean conflicts | 99 |
| Active seat allocations for the hold | 2 |

These are **service-level correctness assertions**, not a production latency or HTTP throughput benchmark. The tests demonstrate that concurrent writers cannot double-book the same two-leg inventory and that a failed second leg leaves neither leg reserved.

## Full-stack smoke test

The CI workflow also starts a fresh Compose environment, builds the website and exercises the HTTP API with [scripts/smoke-test.sh](../scripts/smoke-test.sh). The script checks application health, the packaged React page, both seeded routing examples, account registration, hold and repeat confirmation, a duplicate-booking conflict, unauthenticated access rejection, offline policy retrieval and fallback SSE. All five smoke-check groups passed in the [21 December workflow logs](https://github.com/Sopannikam/RouteWeave/actions/runs/50831318757/job/156879003260).

To reproduce on a fresh isolated local demo database (Bash, curl and jq required):

```sh
docker compose --profile app up -d --build
bash scripts/smoke-test.sh
docker compose --profile app down
```

**The smoke test creates a simulated booking in the demo database.** Do not run it against shared or real inventory.

## Optional HTTP stress test

The [k6 script](../scripts/concurrency.js) sends 100 HTTP attempts to the same two-leg reservation. It expects a single successful hold and 99 conflicts. It requires a fresh seeded database, a valid test JWT, and a raised booking rate limit as described in [backend reliability notes](upgrade-notes.md).

The k6 scenario, long-running Redis performance, and live model-backed generation have not been benchmarked end to end. Do not present the integration-test count as a measured load-test result.
