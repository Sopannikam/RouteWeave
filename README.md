# RouteWeave AI

[![Build and test](https://github.com/Sopannikam/RouteWeave/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Sopannikam/RouteWeave/actions/workflows/ci.yml)

Seat-aware intercity journey planning and transactional booking. RouteWeave finds a journey even when no single seat is free for the entire trip: it can combine seats on the same bus or connect two buses at an intermediate stop.

**[Engineering walkthrough (1:54)](docs/RouteWeave-Engineering-Overview.mp4)** · [API reference](docs/api.md) · [Design notes](docs/design.md) · [Tests and verification](docs/verification.md)

## Try the project

With Docker and Docker Compose installed:

```sh
docker compose --profile app up --build
```

Open [http://127.0.0.1:8080](http://127.0.0.1:8080) to use the React app. Interactive [Swagger UI](http://127.0.0.1:8080/swagger-ui.html) and [application health](http://127.0.0.1:8080/actuator/health) are also available. No AI API key is required for booking or the local policy-search fallback.

On a fresh database, try these seeded journeys:

| Journey | Available option |
| --- | --- |
| Sambhajinagar → Ahilyanagar → Pune | RW101 to Ahilyanagar, then RW202 to Pune. The onward bus leaves 30 minutes after the first arrives. |
| Pune → Sambhajinagar → Nagpur | RW303, changing seats at Sambhajinagar without changing buses. |

Create a demo passenger account, hold a suggested itinerary, then confirm the simulated payment before the hold expires. See the [walkthrough](docs/demo.md) for the scenarios.

For separate Java and React development, environment variables and enabling the AI profile, see [local setup and configuration](docs/local-setup.md).

## Backend design

- **Segment-level inventory:** store one allocation per elementary travel segment, so non-overlapping journeys can reuse a seat. Search returns direct journeys, one seat change or one transfer.
- **Atomic reservations:** lock the selected seats in sorted order with JPA pessimistic locking, recheck availability, then write every leg in a PostgreSQL transaction. A unique partial index prevents overlapping active allocations.
- **Booking lifecycle:** configurable five-minute holds, scheduled expiry with ShedLock, a single simulated payment ledger entry per booking, and asynchronous in-app notifications.
- **Read-heavy search:** optional 45-second Redis cache. Inventory changes invalidate the cache; booking never relies on cached availability.
- **API security and operations:** JWT access tokens, hashed rotating refresh tokens, BCrypt, role checks, rate limits, validation, OpenAPI, request correlation IDs and Actuator/Micrometer metrics.

```mermaid
flowchart LR
    W[React client] --> C[REST controllers]
    C --> S[Search and cache]
    S --> P[Journey planner]
    S -. optional .-> R[(Redis)]
    C --> B[Booking service]
    S --> B
    B --> D[(PostgreSQL)]
    E[Expiry scheduler] --> B
    C --> A[Read-only travel assistant]
    A --> B
    A --> D
    A -. optional .-> M[Spring AI]
```

[Design notes](docs/design.md) explain the interval model, database constraints and transaction boundaries. [Reliability notes](docs/upgrade-notes.md) cover security, cache behavior, expiration, failure handling and limitations.

## AI travel assistant

Ask, for example, “Can I take luggage from Sambhajinagar to Pune?” The assistant combines deterministic route search with version-filtered policy excerpts. When the optional AI profile is enabled, Spring AI uses pgvector embeddings to retrieve relevant excerpts and streams an answer with source references. Resilience4j timeouts and circuit breakers provide a keyword-retrieval fallback.

The assistant cannot reserve seats, change fares or confirm payments. The booking service, not the LLM, determines availability and prices. Policy text is fictional and stored in the [sample policy corpus](docs/policies/sample-operator-policy.md).

## Technology stack

| Area | Technologies |
| --- | --- |
| Backend | Java 21, Spring Boot 3.5, Spring MVC, REST APIs |
| Database and cache | PostgreSQL 16, Spring Data JPA, Hibernate, Flyway, Redis |
| Security | Spring Security, JWT, BCrypt, Bucket4j |
| AI and retrieval | Spring AI, OpenAI, pgvector, Resilience4j |
| Frontend | React, TypeScript, Vite |
| Testing and operations | JUnit 5, Testcontainers, embedded PostgreSQL, Maven, Docker Compose, GitHub Actions, ShedLock, Actuator, Micrometer |

## Test evidence

The [21 December 2026 CI run](https://github.com/Sopannikam/RouteWeave/actions/runs/50831318757) passed all 10 Java tests, the React production build and the Docker Compose smoke test. The PostgreSQL concurrency test includes 100 transactions competing for one two-leg itinerary.

| Correctness assertion | Result |
| --- | ---: |
| Competing transactions | 100 |
| Successful holds | 1 |
| Conflicts | 99 |
| Active allocations for the winning hold | 2 |

The suite also covers transfer selection, same-bus seat changes, expired holds, rollback, repeated simulated payment confirmation, policy-version filtering and offline assistant fallback. The CI workflow builds the packaged Docker application and exercises its HTTP endpoints with a smoke script.

Run the Java tests with `mvn verify`; Docker is needed for the pgvector policy integration test. See [verification](docs/verification.md) for test commands, CI evidence and the optional, unmeasured k6 stress scenario. These results are correctness checks, not production throughput benchmarks.

## Repository layout

```text
src/main/java/weave/
  auth/       account and token management
  booking/    inventory, transactions, expiry and notifications
  ai/         policy retrieval and streamed assistant
  infra/      API, scheduler and request infrastructure
src/main/resources/db/migration/  PostgreSQL schema and demo inventory
src/test/java/weave/              planner and integration tests
frontend/                         React and TypeScript client
docs/                             design, API, configuration and videos
scripts/                          HTTP test and documentation tooling
.github/workflows/                CI and optional video rendering
```

The [original concept video](docs/RouteWeave-Portfolio-Clean.mp4) and engineering walkthrough are documentation assets, not recordings of a live transport operator. The optional Python script only renders the engineering walkthrough.

## Scope

RouteWeave is a self-contained portfolio implementation. Timetables, operator policies and payments are simulated. The planner uses a fixed same-day timetable and supports at most one seat or bus change; there is no integration with real operators, payment providers or live ticket sales. Redis and live AI performance have not been benchmarked, and the optional k6 HTTP stress scenario is not a published result.

## Backend and AI-native upgrade

The upgrade branch adds retry-safe booking holds (optional `Idempotency-Key`), a transactional PostgreSQL outbox for durable in-app notifications and ticket records, and an operator-authorized asynchronous PDF/text ingestion workflow. It retains the seed routes, booking contract, local AI fallback, and simulated payment scope.

- **Operator documents:** authorize an existing account with role `OPERATOR` or `ADMIN`; submit public fictional travel policy PDF/text to `POST /api/operator/documents` (multipart field `file`), then poll `GET /api/operator/documents/{id}`. Documents are limited to 2 MB, 50 PDF pages and 40 chunks. Only publish public policy material: the current demo has one shared operator corpus. Keyword retrieval works without an AI provider; the AI profile embeds chunks with page citations. No OCR.
- **Read-only AI tools:** route search, fare calculation, policy evidence, caller-owned booking status and optional weather. Tools never write reservations or payments; the booking engine remains authoritative. Use the `ai` profile and an API key to enable model calls.
- **Weather:** optional `WEATHER_ENABLED=true` uses Open-Meteo for the four fixed cities. Timeouts and offline fallback keep weather separate from booking correctness. See [provider docs](https://open-meteo.com/en/docs).
- **Production profile:** explicitly configure DB credentials and a strong shared JWT key, enable distributed database rate limits, use trusted TLS termination, and configure host/network access as needed. No actual deployment is included.

See [upgrade design and verification](docs/backend-ai-upgrade.md) for endpoints, job lifecycle, test coverage and known limits.
