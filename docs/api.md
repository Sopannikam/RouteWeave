# HTTP API

Base URL: http://127.0.0.1:8080. JSON requests use Content-Type: application/json.

| Method | Path | Access |
| --- | --- | --- |
| GET | /api/cities | Public |
| GET | /api/routes?from=Sambhajinagar&to=Pune | Public |
| POST | /api/auth/register | Public |
| POST | /api/auth/login | Public |
| POST | /api/holds | Bearer JWT |
| GET | /api/bookings/{id} | Booking owner |
| POST | /api/holds/{id}/confirm | Booking owner |
| POST | /api/assistant | Public (local demo) |

## Journey example

Register an account:

```json
{"email":"sam@example.test","password":"route-demo-123"}
```

Use the returned token in the Authorization header as Bearer <token>. Search for Sambhajinagar to Pune and hold a returned option by submitting the selected bus, seat and stop indices. The initial example is:

```json
[
  {"bus":"RW101","seat":1,"start":0,"end":1},
  {"bus":"RW202","seat":1,"start":0,"end":1}
]
```

The hold response contains a booking UUID and expiration timestamp. Send an empty JSON object to the confirmation endpoint before expiry to simulate paying. The server recomputes the route, times and fare; these fields are never accepted from the client.

An invalid itinerary returns 400. An unavailable seat or expired hold returns 409. Missing credentials return 401 and another passenger's booking returns 404.

## Policy and route assistant

```json
{"question":"Can I take luggage from Sambhajinagar to Pune?"}
```

The response includes the route options, source excerpts with IDs and versions, an answer and the retrieval mode (RAG, VECTOR_EXCERPTS or KEYWORD_EXCERPTS). Excerpts are available without an API key. See design.md for limitations.
