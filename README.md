# RouteWeave

A seat-aware intercity journey planner built around a simple question: if a bus is full for part of the journey, can a passenger still reach the destination using the seats that are actually available?

## How it works

Consider Sam travelling from Sambhajinagar to Pune. RW101 has vacant seats until Ahilyanagar but is full beyond that stop. A conventional search may mark the whole journey unavailable. RouteWeave combines the available first segment with RW202, which departs Ahilyanagar 30 minutes later.

A second example uses Pune → Sambhajinagar → Nagpur. Two different seats are free on different portions of the same bus. The planner suggests a seat change at Sambhajinagar instead of a bus transfer.

Both examples are included in the sample inventory. See [concept walkthrough](docs/demo.md).

## Running the project

Requires Docker, Java 21 and Maven 3.9+, or Docker alone for the combined build.

```sh
docker compose --profile app up --build
```

Open http://127.0.0.1:8080. The bundled frontend can search the sample routes, register a local passenger, hold the itinerary for five minutes and simulate payment.

For development, start a database, then run Spring Boot and React separately:

```sh
docker compose up -d postgres
mvn spring-boot:run
```

In a second terminal:

```sh
cd frontend
npm install
npm run dev
```

Open http://127.0.0.1:5173.

## Implementation

- Java 21, Spring Boot 3.5, Spring MVC, Spring Security and Spring Data JPA.
- PostgreSQL 16, Flyway migrations and a unique active-segment constraint; JPA pessimistic locks protect atomic multi-leg reservations.
- JWT passenger authentication, BCrypt password storage and owner-scoped booking operations.
- React, TypeScript and Vite for search results, seat changes, transfers, hold countdown and simulated confirmation.
- Spring AI with optional OpenAI chat and embedding models, plus pgvector retrieval over versioned sample operator policy sections. No model is permitted to reserve a seat or change availability.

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

Read [the design notes](docs/design.md) for the reservation transaction, half-open intervals, schema and AI trade-offs. [API examples](docs/api.md) cover the main request payloads.

## Policy assistant

Without an API key, the assistant searches the fictional operator's active policy edition and returns the matching text. To enable vector retrieval and generated answers, supply an OpenAI API key locally and activate the ai profile.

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

Try “Can I take luggage from Sambhajinagar to Pune?” The assistant can interpret the city pair, call the normal search service and show retrieved policy sources alongside its answer. Keep API keys out of the repository.

## Tests

```sh
mvn verify
cd frontend
npm install
npm run build
```

Unit tests cover direct selection, seat reuse, same-bus seat changes and transfers. Testcontainers tests target real PostgreSQL/pgvector and cover competing transactions, all-or-nothing holds, expiry, ownership, repeat confirmation and policy-version filtering. Docker is required for the integration tests; they are skipped if Docker is unavailable.

## Project status

Personal portfolio project under active development. This branch contains an expanded implementation, not a production service. The [initial CI run](https://github.com/Sopannikam/RouteWeave/actions/runs/50462073948) passed the Maven build and React production build. Four planner unit tests passed; four database integration tests were skipped because Docker was unavailable on the runner. The PostgreSQL/pgvector flow and live AI profile still need end-to-end verification. The timetable, operator policies and payment flow are simulated; no real tickets are sold. No live bus-operator feed, refunds, multi-day routing or unrestricted graph search is included.
