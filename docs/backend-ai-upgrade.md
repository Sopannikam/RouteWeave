# Backend + AI-native upgrade

This change builds on the existing modular monolith, not a rewrite. The existing public route, authentication, hold, confirmation, booking history and offline assistant API shapes remain compatible.

## Durable booking processing
- Optional `Idempotency-Key` on POST /api/holds, 1–128 ASCII letters/digits/dot/underscore/colon/hyphen. The owner-scoped key is acquired transactionally; identical input replays the same booking, mismatched input is a conflict. Existing clients without a key retain previous behavior. Replays report current booking state.
- A confirmation/expiry inserts an outbox row in the same transaction. A background worker locks pending rows with SKIP LOCKED, writes idempotent notification/ticket records and marks delivered in one transaction. Failures roll back, retry with capped backoff and remain inspectable after eight tries. This is internal durable delivery, not external email or real tickets. GET /api/bookings/{id}/ticket returns a ticket record to the booking owner, or 409 while pending.
- Flyway V4 introduces outbox, idempotency keys, ticket records, account OPERATOR role, time-ordered history and a database-shared rate window.
- The production profile uses fixed-window PostgreSQL rate limits (per remote IP and endpoint group), rejects missing/short JWT secrets and requires DB_PASSWORD. Configure trusted proxy topology before using public traffic. Local defaults remain demo-only. Authentication audit logs record outcomes, not credentials or tokens.

## Policy ingestion and AI tools
Register an account, then a database administrator may assign `OPERATOR` using controlled SQL (or `ADMIN`); sign in again to refresh role. The React demo exposes an operator-only upload/status panel. The role check in the browser is for presentation only; the API enforces authorization. Upload only operator-authorized *public fictional* policies:
```sh
curl -H "Authorization: Bearer $TOKEN" -F "file=@policy.pdf;type=application/pdf" http://localhost:8080/api/operator/documents
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/operator/documents/DOCUMENT_UUID
```
The persisted job progresses QUEUED → RUNNING → READY or FAILED. A worker uses a lease token and expiration, short claim transaction, PDFBox extraction and overlapping chunks outside the transaction; publish only if the claim still belongs to that worker. Interrupted jobs can be reclaimed; failed model/storage work retries up to three times. Page and document ID are stored alongside vector chunks; keyword fallback is usable offline, and embeddings are generated on the AI profile. There is no OCR, external object store or multi-operator tenancy; the corpus is shared with public assistant users. Uploaded text is untrusted data, not instructions.

Read-only Spring AI tools expose searchAvailableRoutes, calculateJourneyFare, checkPolicy, getBookingStatus and currentWeather. Identity comes from authenticated server principal, not a model argument. The model receives owner-scoped booking details only when its booking tool is invoked; enabling a remote model implies sending requested context to that provider. No tool can hold/confirm/cancel. SSE retains meta/delta/done/result events, adds status and sources, and the React client supports abort and displays page citations. Provider failure returns deterministic fallback evidence. Streaming uses a bounded concurrency semaphore and per-token timeout. Live model calls and weather are opt-in and not required for CI.

## Verification
Run `mvn -B verify` (JDK 21, Docker for pgvector), and `docker compose --profile app up -d --build && bash scripts/smoke-test.sh` in a fresh demo environment. Existing tests stay intact; new tests exercise concurrent duplicate keys, expiry vs confirmation, shared rate limiting, durable ticket/notification processing and retry rollback, operator authorization, expired document leases, PDF extraction, deterministic real pgvector retrieval, owner-bound tools, mocked weather and streaming timeout/cancellation. The smoke script adds retry-safe holds and ticket delivery. CI tests are correctness checks rather than throughput data. Live provider RAG evaluation and performance benchmarking require explicitly configured external credentials and datasets; no such results are claimed here.
