# HTTP API

Base URL: http://127.0.0.1:8080. [Interactive OpenAPI](http://127.0.0.1:8080/swagger-ui.html) lists the endpoints.

| Method | Path | Access |
| --- | --- | --- |
| GET | /api/cities | Public |
| GET | /api/routes?from=Sambhajinagar&to=Pune&page=0&size=20 | Public |
| POST | /api/auth/register | Public |
| POST | /api/auth/login | Public |
| POST | /api/auth/refresh | Valid refresh token |
| POST | /api/auth/logout | Refresh token |
| POST | /api/holds | Bearer JWT |
| GET | /api/bookings?page=0&size=20 | Passenger |
| GET | /api/bookings/{id} | Booking owner |
| POST | /api/holds/{id}/confirm | Booking owner |
| GET | /api/notifications | Passenger |
| GET | /api/admin/booking-counts | ADMIN |
| POST | /api/assistant | Public |
| POST | /api/assistant/stream | Public, SSE |
| GET | /actuator/health | Public |
| GET | /actuator/prometheus | ADMIN |

Register using `{"email":"sam@example.test","password":"route-demo-123"}`. Keep the returned access JWT in memory and include it as `Authorization: Bearer <token>`. It expires after 15 minutes; the rotating refresh token is exchanged with `{"refreshToken":"<token>"}`.

## Example: two-leg hold

```json
[
  {"bus":"RW101","seat":1,"start":0,"end":1},
  {"bus":"RW202","seat":1,"start":0,"end":1}
]
```

The hold response contains a booking UUID and expiry timestamp. Send a POST request to the confirmation endpoint before expiry to simulate payment. No body is required; an empty JSON object is also accepted. The server recomputes itinerary times and fares. Repeated confirmation returns the existing confirmed booking; an expired hold cannot confirm.

Validation errors return 400, unavailable seats or expired holds return 409, owner-scoped missing bookings return 404, and rate limits return 429. Unauthenticated requests to protected endpoints return 401; a non-admin request to an admin endpoint returns 403. Error bodies include code, message, timestamp and correlation ID. Authentication failures may be handled by Spring Security.

## Assistant

```json
{"question":"Can I take luggage from Sambhajinagar to Pune?"}
```

The JSON endpoint returns routes, policy sources, answer, and retrieval mode. The streaming endpoint uses a POST body and emits SSE `meta`, `delta`, `done`, or a fallback `result` event; each data field is JSON. No API key is required for keyword fallback. Generated responses and vector search require an OpenAI key and the `ai` profile.

## Running an HTTP example

With the application running on a fresh demo database, these Bash commands search for a transfer, register a temporary demo passenger and reserve the returned legs. They require `curl` and `jq`. For the full repeatable verification flow see [scripts/smoke-test.sh](../scripts/smoke-test.sh).

```bash
base=http://127.0.0.1:8080
curl -fsS "$base/api/routes?from=Sambhajinagar&to=Pune" | jq
auth=$(curl -fsS -H 'Content-Type: application/json' \
  --data '{"email":"sam@example.test","password":"route-demo-123"}' \
  "$base/api/auth/register")
token=$(jq -r '.token' <<<"$auth")
legs='[{"bus":"RW101","seat":1,"start":0,"end":1},{"bus":"RW202","seat":1,"start":0,"end":1}]'
held=$(curl -fsS -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $token" --data "$legs" "$base/api/holds")
id=$(jq -r '.id' <<<"$held")
curl -fsS -X POST -H "Authorization: Bearer $token" "$base/api/holds/$id/confirm" | jq
curl -fsS -H 'Content-Type: application/json' \
  --data '{"question":"luggage allowance"}' "$base/api/assistant" | jq
```

The sample email is fictional. If the account already exists, use the login endpoint instead of registering. Do not reuse sample credentials or share returned tokens outside a local demonstration. The fixed leg example assumes the seed seats have not been reserved.
