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

The hold response contains a booking UUID and expiry timestamp. Send an empty JSON object to the confirmation endpoint before expiry to simulate payment. The server recomputes itinerary times and fares. Repeated confirmation returns the existing confirmed booking; an expired hold cannot confirm.

Validation errors return 400, unavailable seats or expired holds return 409, owner-scoped missing bookings return 404, and rate limits return 429. Error bodies include code, message, timestamp and correlation ID. Authentication failures may be handled by Spring Security.

## Assistant

```json
{"question":"Can I take luggage from Sambhajinagar to Pune?"}
```

The JSON endpoint returns routes, policy sources, answer, and retrieval mode. The streaming endpoint uses a POST body and emits SSE `meta`, `delta`, `done`, or a fallback `result` event; each data field is JSON. No API key is required for keyword fallback. Generated responses and vector search require an OpenAI key and the `ai` profile.
