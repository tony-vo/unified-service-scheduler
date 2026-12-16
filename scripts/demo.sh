#!/usr/bin/env bash
# A guided tour of the API with cURL, against the demo data. Start the service first (see README.md), then:
#
#   ./scripts/demo.sh                 # against http://localhost:8080
#   BASE_URL=http://host:8080 ./scripts/demo.sh
#
# The tour books a morning at Riverside Motors until it is full, shows the 409 with alternatives, the
# idempotent replay and the validation errors, cancels a booking to free its bay and technician, then cancels
# everything it booked, so it can be run again. Uses jq or python3 to pretty-print JSON when available.
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
API="$BASE_URL/api/v1"

RIVERSIDE="d1000000-0000-0000-0000-000000000001"
ALEX="c1000000-0000-0000-0000-000000000001"     # owns the Golf and the Leaf
SAM="c1000000-0000-0000-0000-000000000002"      # owns the Focus
JORDAN="c1000000-0000-0000-0000-000000000003"   # owns the Tesla
GOLF="e1000000-0000-0000-0000-000000000001"
LEAF="e1000000-0000-0000-0000-000000000002"
FOCUS="e1000000-0000-0000-0000-000000000003"
TESLA="e1000000-0000-0000-0000-000000000004"

HEADERS="$(mktemp)"
BOOKED=""
trap 'rm -f "$HEADERS"' EXIT

pretty() {
  if command -v jq >/dev/null 2>&1; then jq .
  elif command -v python3 >/dev/null 2>&1; then python3 -m json.tool
  else cat; echo
  fi
}

# The two summaries below use jq when it is installed, then python3, and otherwise print the whole JSON.
first_slots() {
  if command -v jq >/dev/null 2>&1; then
    jq '{timeZone, durationMinutes, slotCount: (.slots | length), firstSlots: .slots[:3]}'
  elif command -v python3 >/dev/null 2>&1; then
    python3 -c 'import json, sys
d = json.load(sys.stdin)
print(json.dumps({"timeZone": d["timeZone"], "durationMinutes": d["durationMinutes"],
                  "slotCount": len(d["slots"]), "firstSlots": d["slots"][:3]}, indent=2))'
  else pretty
  fi
}

day_sheet() {
  if command -v jq >/dev/null 2>&1; then
    jq -r '.[] | "\(.startTime)  \(.status)  \(.serviceType.code)  \(.technician.name) in \(.serviceBay.name)"'
  elif command -v python3 >/dev/null 2>&1; then
    python3 -c 'import json, sys
for a in json.load(sys.stdin):
    print("%s  %s  %s  %s in %s" % (a["startTime"], a["status"], a["serviceType"]["code"],
                                    a["technician"]["name"], a["serviceBay"]["name"]))'
  else pretty
  fi
}

step() { printf '\n\033[1m== %s\033[0m\n' "$*"; }

# date arithmetic that works with GNU date (Linux) and BSD date (macOS)
days_from_today() {
  date -d "+$1 days" "+$2" 2>/dev/null || date -v "+$1d" "+$2"
}

london_offset() {
  local offset
  offset="$(TZ=Europe/London date -d "$1 10:00" +%z 2>/dev/null || TZ=Europe/London date -j -f '%Y-%m-%d %H:%M' "$1 10:00" +%z)"
  echo "${offset:0:3}:${offset:3:2}"
}

# The first Monday to Friday at least two days ahead, so the tour never runs into "now" or a weekend.
i=2
while [ "$(days_from_today "$i" %u)" -gt 5 ]; do i=$((i + 1)); done
DAY="$(days_from_today "$i" %F)"
OFFSET="$(london_offset "$DAY")"
AT_10="${DAY}T10:00:00${OFFSET}"
AT_1030="${DAY}T10:30:00${OFFSET}"
AT_1005="${DAY}T10:05:00${OFFSET}"

# book CUSTOMER VEHICLE START [IDEMPOTENCY_KEY]: prints the status line, key headers and the body
book() {
  local key_header=()
  if [ -n "${4:-}" ]; then key_header=(-H "Idempotency-Key: $4"); fi
  local body
  body="$(curl -sS -D "$HEADERS" -H 'Content-Type: application/json' ${key_header[@]+"${key_header[@]}"} \
    -d "{\"dealershipId\":\"$RIVERSIDE\",\"customerId\":\"$1\",\"vehicleId\":\"$2\",\"serviceTypeCode\":\"OIL_CHANGE\",\"startTime\":\"$3\",\"notes\":\"Booked by demo.sh\"}" \
    "$API/appointments")"
  grep -iE '^(HTTP/|location:|idempotent-replayed:)' "$HEADERS" | tr -d '\r'
  echo "$body" | pretty
  local id
  id="$(grep -i '^location:' "$HEADERS" | tr -d '\r' | sed 's#.*/##' || true)"
  if [ -n "$id" ]; then LAST_ID="$id"; case " $BOOKED " in *" $id "*) ;; *) BOOKED="$BOOKED $id" ;; esac; fi
}

step "Dealerships, with their time zone and opening hours"
curl -sS "$API/dealerships" | pretty

step "Service catalogue: duration and the skill a technician needs"
curl -sS "$API/service-types" | pretty

step "Free 60-minute oil-change start times at Riverside on $DAY (first three)"
curl -sS "$API/dealerships/$RIVERSIDE/availability?serviceType=OIL_CHANGE&date=$DAY" | first_slots

KEY="demo-$(date +%s)-$$"
step "Book Alex's Golf at 10:00 local time, with Idempotency-Key $KEY"
book "$ALEX" "$GOLF" "$AT_10" "$KEY"
GOLF_ID="$LAST_ID"

step "Retry the same request with the same key: the original comes back, nothing is booked twice"
book "$ALEX" "$GOLF" "$AT_10" "$KEY"

step "Book the Leaf and the Focus at 10:00: the other two general technicians and bays"
book "$ALEX" "$LEAF" "$AT_10"
book "$SAM" "$FOCUS" "$AT_10"

step "Book the Tesla at 10:00: all three bays and qualified technicians are taken -> 409 with alternatives"
book "$JORDAN" "$TESLA" "$AT_10"

step "Book the Golf again at 10:30: it is already in the workshop -> 409 VEHICLE_ALREADY_BOOKED"
book "$ALEX" "$GOLF" "$AT_1030"

step "Start at 10:05: not on the 15-minute grid -> 422 START_TIME_NOT_ALIGNED"
book "$JORDAN" "$TESLA" "$AT_1005"

step "Cancel the Golf's appointment: its bay and technician are free at once"
curl -sS -X POST "$API/appointments/$GOLF_ID/cancel" | pretty

step "Now the Tesla fits at 10:00"
book "$JORDAN" "$TESLA" "$AT_10"

step "Riverside's day sheet for $DAY"
curl -sS "$API/dealerships/$RIVERSIDE/appointments?date=$DAY" | day_sheet

step "Business metrics, as Prometheus scrapes them"
curl -sS "$BASE_URL/actuator/prometheus" | grep -E '^scheduler_(bookings_total|booking_conflict_retries_total)' || true

step "Clean up: cancel everything this tour booked"
for id in $BOOKED; do
  curl -sS -o /dev/null -w "cancel $id -> HTTP %{http_code}\n" -X POST "$API/appointments/$id/cancel"
done
