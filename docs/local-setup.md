# Local setup and configuration

## Run the packaged website

With Docker and Docker Compose installed:

```sh
docker compose --profile app up -d --build
docker compose --profile app ps
```

Open [the application](http://127.0.0.1:8080), [Swagger UI](http://127.0.0.1:8080/swagger-ui.html), or [health](http://127.0.0.1:8080/actuator/health). The packaged app includes the Vite/React build; PostgreSQL with pgvector and Redis are started by Compose. Sample inventory is installed by Flyway.

Stop with `docker compose --profile app down`. The database volume is retained, so bookings remain available after restarting. To reproduce the original seed scenarios, use a fresh demo database; do not discard an existing database volume unless its data is expendable.

## Run the backend and frontend separately

Requirements: JDK 21, Maven 3.9+, Node.js 22, npm and Docker Compose.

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

Open [the Vite development server](http://127.0.0.1:5173). Vite proxies API calls to port 8080. The bare backend root at 8080 is an API landing page until a frontend build is packaged.

## Environment variables

The following are optional local-development overrides. Do not put secrets in Git. Set variables for the Java process or use an untracked `.env` for variables explicitly passed to the application by Compose.

| Variable | Default | Purpose |
| --- | --- | --- |
| `DB_URL` | `jdbc:postgresql://localhost:5432/routeweave` | PostgreSQL JDBC URL (Compose sets the container address) |
| `DB_USER`, `DB_PASSWORD` | `routeweave` | Local demo credentials; override for other environments |
| `ROUTEWEAVE_JWT_SECRET` | Random per process | At least 32 bytes when configured; signing keys are not shared by default |
| `CACHE_ENABLED` | `false` outside Compose | Enable Redis browsing cache (Compose enables it) |
| `REDIS_HOST`, `REDIS_PORT` | `localhost`, `6379` | Redis address |
| `HOLD_SECONDS` | `300` | Hold duration |
| `EXPIRY_SCAN_MS` | `60000` | Delay between expiry scans |
| `AI_TIMEOUT_SECONDS` | `8` | AI call timeout |
| `OPENAI_API_KEY` | Not set | Required only when running the `ai` profile |
| `CHAT_MODEL` | `gpt-4o-mini` | Chat model for the optional AI profile |

### Enable model-backed recommendations

No key is required to run the regular application or use the local policy fallback. To enable OpenAI-backed generation and vector retrieval, start PostgreSQL and Redis with Compose, set your key in the environment, and run:

PowerShell:

```powershell
$env:OPENAI_API_KEY = "<your-key>"
mvn spring-boot:run '-Dspring-boot.run.profiles=ai'
```

Bash:

```bash
export OPENAI_API_KEY="<your-key>"
mvn spring-boot:run -Dspring-boot.run.profiles=ai
```

The model-backed mode has not been benchmarked with a live provider. Requests may incur provider costs. See [design notes](design.md) and [API reference](api.md).

## Troubleshooting

- Port conflicts: ensure local ports 5432, 6379, 8080 and 5173 (for Vite) are available. Compose binds its published ports to loopback.
- Database startup: use `docker compose ps` and `docker compose logs postgres`; Flyway runs on application startup.
- A route no longer shows the example seat: a previous booking may have consumed the sample inventory. Use a fresh isolated demo database for repeatable scenarios.
- No API key: keyword retrieval and deterministic routes should still work.
- Docker build: the application JAR is packaged as `target/routeweave.jar` (stable across Maven versions). The Docker image runs it as a non-root user.
