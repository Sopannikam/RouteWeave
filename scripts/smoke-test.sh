#!/usr/bin/env bash
# Run only against a fresh local/demo database. This creates a simulated booking.
set -euo pipefail

base="${BASE_URL:-http://127.0.0.1:8080}"
ready=false
for ((attempt=1; attempt<=90; attempt++)); do
  if curl -fsS --max-time 5 "$base/actuator/health" | jq -e '.status == "UP"' >/dev/null 2>&1; then
    ready=true
    break
  fi
  sleep 2
done
if [[ "$ready" != true ]]; then echo "Application did not become healthy" >&2; exit 1; fi

# Verify that the built React site, and not just the API placeholder, is served.
page=$(curl -fsS "$base/")
grep -Fq 'id="root"' <<<"$page"
curl -fsS "$base/api/cities" | jq -e 'index("Sambhajinagar") != null' >/dev/null
echo "PASS: React page, health and cities"

transfer=$(curl -fsS "$base/api/routes?from=Sambhajinagar&to=Pune" | jq -ce 'first(.[] | select(.type == "TRANSFER" and .fare == 750 and .legs[0].bus == "RW101" and .legs[1].bus == "RW202"))')
curl -fsS "$base/api/routes?from=Pune&to=Nagpur" | jq -e 'any(.[]; .type == "SEAT_CHANGE" and .legs[0].seat != .legs[1].seat)' >/dev/null
echo "PASS: seeded bus transfer and same-bus seat change"

email="smoke-$(date +%s)-${RANDOM}@example.test"
credentials=$(jq -cn --arg email "$email" '{email:$email,password:"routeweave-smoke-test"}')
auth=$(curl -fsS -H "Content-Type: application/json" --data "$credentials" "$base/api/auth/register")
token=$(jq -er '.token' <<<"$auth")
legs=$(jq -c '[.legs[] | {bus,seat,start,end}]' <<<"$transfer")
held=$(curl -fsS -H "Idempotency-Key: smoke-hold" -H "Content-Type: application/json" -H "Authorization: Bearer $token" --data "$legs" "$base/api/holds")
jq -e '.state == "HELD" and (.itinerary.legs | length) == 2 and .expiresAt != null' <<<"$held" >/dev/null
id=$(jq -er '.id' <<<"$held")
curl -fsS -H "Idempotency-Key: smoke-hold" -H "Content-Type: application/json" -H "Authorization: Bearer $token" --data "$legs" "$base/api/holds" | jq -e --arg id "$id" '.id == $id' >/dev/null
for attempt in 1 2; do
  curl -fsS -H "Content-Type: application/json" -H "Authorization: Bearer $token" --data '{}' "$base/api/holds/$id/confirm" | jq -e --arg id "$id" '.id == $id and .state == "CONFIRMED"' >/dev/null
done
curl -fsS -H "Authorization: Bearer $token" "$base/api/bookings/$id" | jq -e --arg id "$id" '.id == $id and .state == "CONFIRMED"' >/dev/null
status=$(curl -sS -o /dev/null -w "%{http_code}" -H "Content-Type: application/json" -H "Authorization: Bearer $token" --data "$legs" "$base/api/holds")
[[ "$status" == 409 ]]
status=$(curl -sS -o /dev/null -w "%{http_code}" "$base/api/bookings/$id")
[[ "$status" == 401 ]]
echo "PASS: auth, atomic hold, retry-safe hold, repeat confirmation, ownership access and conflict response"
ticket_ready=false
for ((attempt=1; attempt<=15; attempt++)); do
  if curl -fsS -H "Authorization: Bearer $token" "$base/api/bookings/$id/ticket" 2>/dev/null | jq -e --arg id "$id" '.bookingId == $id' >/dev/null 2>&1; then ticket_ready=true; break; fi
  sleep 1
done
[[ "$ticket_ready" == true ]]
echo "PASS: durable asynchronous ticket delivery"

curl -fsS -H "Content-Type: application/json" --data '{"question":"luggage allowance"}' "$base/api/assistant" | jq -e '.mode == "KEYWORD_EXCERPTS" and any(.sources[]; .version == "2026-01" and (.content | contains("15 kg")))' >/dev/null
echo "PASS: offline assistant with current sample policy source"
stream=$(curl -fsS --max-time 15 -H "Content-Type: application/json" -H "Accept: text/event-stream" --data '{"question":"luggage allowance"}' "$base/api/assistant/stream")
grep -Eq '^event:[[:space:]]*result' <<<"$stream"
grep -Fq "KEYWORD_EXCERPTS" <<<"$stream"
echo "PASS: offline SSE fallback event"
