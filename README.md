# RouteWeave AI

A full-stack intercity journey planner that finds available seat combinations across a route, even when there is no single seat available for the entire journey.

**[Watch the engineering walkthrough (1:54)](docs/RouteWeave-Engineering-Overview.mp4)** — Sam's journey, seat changes, bus transfers, booking reliability and the travel assistant. [Original concept video](docs/RouteWeave-Portfolio-Clean.mp4).

## Features

- **Seat-aware search:** find direct journeys, combine different seats on the same bus, or transfer to another bus at an intermediate stop.
- **Segment-level reservations:** reuse the same seat for passengers travelling on non-overlapping portions of a route.
- **Concurrent booking:** reserve every leg in one transaction using JPA pessimistic locking and a PostgreSQL unique active-segment constraint.
- **Passenger accounts:** JWT authentication, BCrypt password hashing and owner-scoped booking access.
- **Reservation lifecycle:** configurable five-minute holds, scheduled expiry with ShedLock, idempotent simulated payment ledger and asynchronous in-app notifications.
- **Reliability:** optional 45-second Redis browsing cache, request deadlines and circuit breakers around AI calls, keyword fallback and streaming assistant responses.
- **API and security:** OpenAPI, paginated search/history, consistent validation errors, rotating hashed refresh tokens, role-based admin metrics and request rate limits.
- **Observability:** Actuator, Micrometer/Prometheus, booking counters and correlation IDs.
- **AI travel assistant:** interpret natural-language journey requests with Spring AI and retrieve relevant operator policy excerpts using pgvector similarity search, version filtering and source references.

## Journey examples

**Sambhajinagar → Ahilyanagar → Pune**

Sam wants to travel to Pune, but RW101 is fully booked after Ahilyanagar. RouteWeave finds an available seat on RW101 for the first segment and connects it with RW202, departing Ahilyanagar 30 minutes later.

**Pune → Sambhajinagar → Nagpur**

Two different seats are available on separate portions of the same bus. RouteWeave suggests changing seats at Sambhajinagar instead of transferring to another vehicle.

Both scenarios are included in the sample inventory. See the [product walkthrough](docs/demo.md).

## Technology stack

| Layer | Technologies |
| --- | --- |
| Backend | Java 21, Spring Boot 3.5, Spring MVC, REST APIs |
| Persistence | PostgreSQL 16, Spring Data JPA, Hibernate, Flyway, Redis |
| Security | Spring Security, JWT, BCrypt, Bucket4j |
| AI and RAG | Spring AI, OpenAI, embeddings, pgvector, Resilience4j |
| Frontend | React, TypeScript, Vite |
| Testing | JUnit 5, Testcontainers |
| Build and deployment | Maven, Docker, Docker Compose, GitHub Actions, ShedLock, Actuator, Micrometer |

## Architecture

```mermaid
flowchart LR
    W[React web app] --> C[REST controllers]
    C --> P[Journey planner]
    C --> B[Booking service]
    B --> D[(PostgreSQL)]
    C --> A[Travel assistant]
    A --> P
    A --> D
    A -. optional .-> M[Spring AI models]
```

The route planner calculates availability using half-open stop intervals. Redis is an optional browsing cache and never decides whether a booking may proceed. The booking service verifies seat availability again inside a database transaction before creating a hold. The AI assistant has read-only access to route search and policy retrieval; booking decisions and fare calculations remain deterministic.

See the [backend reliability update](docs/upgrade-notes.md) for expiry, caching, security, and known limitations. See [design notes](docs/design.md) for the reservation model, transaction boundaries, database schema and AI architecture. The [API reference](docs/api.md) includes request and response examples.

## Running locally

With Docker installed:

```sh
docker compose --profile app up --build
```

Open http://127.0.0.1:8080. Search either sample journey, register a passenger account, reserve the selected itinerary and confirm the simulated booking.

To run the backend and frontend separately, use Java 21, Maven and Node.js:

```sh
docker compose up -d postgres redis
mvn spring-boot:run
```

In a second terminal:

```sh
cd frontend
npm install
npm run dev
```

Open http://127.0.0.1:5173.

## AI travel assistant

The assistant uses retrieval-augmented generation to answer questions against a versioned corpus of sample operator policies. Policy excerpts are available without an API key. Enable vector retrieval and generated answers by supplying an OpenAI API key locally and activating the `ai` profile.

PowerShell:

```powershell
$env:OPENAI_API_KEY = "your-key"
mvn spring-boot:run '-Dspring-boot.run.profiles=ai'
```

Bash:

```bash
export OPENAI_API_KEY="your-key"
mvn spring-boot:run -Dspring-boot.run.profiles=ai
```

Example: “Can I take luggage from Sambhajinagar to Pune?” The assistant returns matching journeys and relevant policy references, alongside a generated explanation when the AI profile is enabled.

## Testing and verification

```sh
mvn verify
cd frontend
npm install
npm run build
```

The [verified CI run](https://github.com/Sopannikam/RouteWeave/actions/runs/50504266201) passed both the Maven and React production builds. All eight JUnit tests passed without skips: four planner tests, three native PostgreSQL booking integration tests and one pgvector policy integration test.

In the booking concurrency test, 100 virtual-thread tasks compete for the same two-leg itinerary. The assertions passed: **one successful hold, 99 conflicts and exactly two active allocations** (one per leg). The suite also verifies persisted expiration, atomic rollback and repeat confirmation of the simulated payment ledger. This is a service-level concurrency test, not an HTTP throughput benchmark.

The Redis cache, live AI provider and k6 HTTP stress script have not been benchmarked end to end. The policy integration test verifies keyword fallback and version filtering without an API key. See [upgrade notes](docs/upgrade-notes.md) for limitations and reproducible commands.

## Project scope

RouteWeave is a self-contained portfolio implementation using fictional intercity timetables, sample operator policies and simulated payments. The journey engine supports direct travel and up to one seat change or bus transfer. It does not connect to real transport operators or sell actual tickets.
