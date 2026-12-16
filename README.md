# Unified Service Scheduler

A REST backend that books car-service appointments at dealerships. A booking is confirmed only when a service
bay **and** a technician qualified for the job are both free for its whole duration. PostgreSQL guarantees that
no bay, technician or vehicle is ever double-booked, even when requests race each other across replicas.

This is a submission for **Scenario A** of the Keyloop coding challenge, backend option. The client side is
stubbed with an OpenAPI contract, Swagger UI and a cURL tour.

| | |
|---|---|
| System design document | [docs/system-design.md](docs/system-design.md) |
| API contract (OpenAPI 3.1) | [docs/openapi.json](docs/openapi.json), browsable at <http://localhost:8080/swagger-ui.html> while the service runs |
| cURL tour | [scripts/demo.sh](scripts/demo.sh) |
| Stack | Java 17, Spring Boot 4.2, PostgreSQL 18, Flyway, Micrometer (Prometheus, OpenTelemetry) |

## Quick start (no Docker needed)

You need JDK 17 or later and nothing else. The Maven Wrapper downloads Maven, and PostgreSQL 18 runs from
embedded binaries.

```bash
./mvnw spring-boot:test-run          # Windows: mvnw.cmd spring-boot:test-run
```

This starts PostgreSQL 18 on port 54320, applies the schema and the demo data, and serves the API on
<http://localhost:8080> with readable console logs. The database files are kept in `.local-postgres/`, so
bookings survive a restart; delete that folder to start fresh. The first run downloads dependencies and takes a
few minutes. Stop the service with Ctrl+C. Maven may then report a build failure for the stopped process; that
is expected.

Then, in a second terminal:

```bash
./scripts/demo.sh                    # a guided tour; it cancels everything it booked when it finishes
```

Or open <http://localhost:8080/swagger-ui.html> and use "Try it out": the request examples use the demo data;
set `startTime` to a weekday within the next 90 days.

### With PostgreSQL in Docker

```bash
docker compose up -d --wait          # PostgreSQL 18 on localhost:5432, user/password scheduler
./mvnw spring-boot:run               # logs are JSON; add -Dspring-boot.run.profiles=local for plain text
```

This path was not exercised when the project was built: there was no Docker on that machine. The embedded
path above is the one tested end to end.

### Against any PostgreSQL 13+

Build the jar, then point it at your database:

```bash
./mvnw package
DB_URL=jdbc:postgresql://host:5432/scheduler DB_USERNAME=... DB_PASSWORD=... \
  java -jar target/unified-service-scheduler-0.1.0-SNAPSHOT.jar --spring.profiles.active=prod
```

Flyway creates the schema at startup. The database user must be allowed to create the `btree_gist` extension;
since PostgreSQL 13 it is a trusted extension, so the owner of the database can. The `prod` profile skips the
demo data and samples 10% of traces.

## Build and test

```bash
./mvnw test       # 113 tests in about 40 seconds; starts its own PostgreSQL 18, no Docker needed
./mvnw package    # runs the tests and builds target/unified-service-scheduler-0.1.0-SNAPSHOT.jar
```

The integration tests run against real PostgreSQL, because the exclusion constraints that prevent double-booking
exist only there. An in-memory database would hide exactly the behaviour that matters.

| Tests | What they show |
|---|---|
| `TimeSlotTest`, `OpeningHoursTest`, `BookingPolicyTest`, `WorkshopScheduleTest` | The scheduling rules as plain unit tests, with no Spring: half-open overlaps, opening hours in the dealership's time zone across daylight saving, the time rules, and allocation of the least-loaded qualified technician |
| `BookingApiIntegrationTest` | The acceptance criteria end to end over HTTP: allocation, 409s naming the missing resource with alternatives the vehicle can actually take, back-to-back jobs, the vehicle rule, every 4xx code, idempotent retries, cancellation and the day sheet |
| `AvailabilityApiIntegrationTest` | Free start times, and every start time listed can actually be booked |
| `AppointmentConstraintsIntegrationTest` | PostgreSQL itself refuses overlapping bookings written with plain SQL, whoever writes them |
| `BookingLocksIntegrationTest` | Only bookings for the same workshop day or the same vehicle wait for each other, and the locks go when the transaction ends |
| `ConcurrentBookingIntegrationTest` | Simultaneous requests: 12 for 2 bays and 2 technicians (exactly 2 confirmed, 10 refused); 6 for 6 free bays (all 6 confirmed, with no retries); one vehicle 8 times at one dealership and 4 times at four (booked once). Any other outcome, such as a deadlock, fails the test |
| `BookingRaceRetryIntegrationTest` | Staged races. A writer that skips the locks commits between the service's read and its insert: the constraint fires and the service retries onto the next free bay and technician, or answers 409 `BOOKING_CONTENTION` after 3 attempts. A client retry with the same `Idempotency-Key`, sent while the original is still running, waits for it and gets the original back |
| `OperationsIntegrationTest`, `OpenApiContractTest`, `DemoDataMigrationTest`, `ReferenceDataApiIntegrationTest`, `PostgresErrorsTest` | Health probes and booking metrics; the published contract matches the code; the demo data loads and can be re-applied |

The tests run with the JVM time zone set to Asia/Kathmandu (UTC+05:45), so code that leans on the machine's
time zone fails in the build rather than in production. After an intended API change, regenerate the contract
with `./mvnw test -Dtest=OpenApiContractTest -DupdateContract=true` and review the diff.

## API

All paths are under `/api/v1`. Times are ISO-8601 with an offset on the way in and UTC on the way out.

| Method and path | Purpose | Success | Errors |
|---|---|---|---|
| `GET /service-types` | Service catalogue: duration and the skill a technician needs | 200 | |
| `GET /dealerships` | Dealerships with their time zone and opening hours | 200 | |
| `GET /dealerships/{id}/availability?serviceType=&date=` | Start times when a bay and a qualified technician are both free for the whole job | 200 | 400, 404, 422 |
| `POST /appointments` | Check, allocate and confirm a booking; optional `Idempotency-Key` header | 201 and `Location` | 400, 404, 409, 422 |
| `GET /appointments/{id}` | One appointment | 200 | 400, 404 |
| `POST /appointments/{id}/cancel` | Cancel, freeing the bay and technician at once | 200 | 400, 404 |
| `GET /dealerships/{id}/appointments?date=` | The dealership's day sheet, in start order | 200 | 400, 404 |

A booking names the dealership, customer, vehicle, service type and start time. The service chooses the
technician and the bay:

```http
POST /api/v1/appointments
Content-Type: application/json
Idempotency-Key: 9b2f4c1e-7d1a-4c55-a1e2-3f0c8d7b6a10

{
  "dealershipId": "d1000000-0000-0000-0000-000000000001",
  "customerId": "c1000000-0000-0000-0000-000000000001",
  "vehicleId": "e1000000-0000-0000-0000-000000000001",
  "serviceTypeCode": "OIL_CHANGE",
  "startTime": "2026-12-17T10:00:00Z"
}
```

```http
HTTP/1.1 201
Location: http://localhost:8080/api/v1/appointments/422b2039-15b1-41d6-bccb-7679e4474fd4
Idempotent-Replayed: false

{
  "id": "422b2039-15b1-41d6-bccb-7679e4474fd4",
  "status": "CONFIRMED",
  "serviceType": { "code": "OIL_CHANGE", "name": "Oil and filter change" },
  "technician": { "id": "a1000000-0000-0000-0000-000000000001", "name": "Ava Patel" },
  "serviceBay": { "id": "b1000000-0000-0000-0000-000000000001", "name": "Bay 1" },
  "startTime": "2026-12-17T10:00:00Z",
  "endTime": "2026-12-17T11:00:00Z",
  ...
}
```

Every error is RFC 9457 `application/problem+json` with a stable `code` to branch on and the `traceId` to quote
to support. When the slot is taken, the 409 says what was missing and offers the next free start times:

```json
{
  "status": 409,
  "title": "Slot unavailable",
  "code": "SLOT_UNAVAILABLE",
  "detail": "Neither a service bay nor a qualified technician is free for the whole of the requested time.",
  "missingResources": ["SERVICE_BAY", "QUALIFIED_TECHNICIAN"],
  "alternatives": [
    { "startTime": "2026-12-17T11:00:00Z", "endTime": "2026-12-17T12:00:00Z" },
    { "startTime": "2026-12-17T11:15:00Z", "endTime": "2026-12-17T12:15:00Z" }
  ],
  "traceId": "2da6d5877ab015b57de62bd2d314a224"
}
```

| Status | `code` | When |
|---|---|---|
| 400 | `VALIDATION_FAILED` | A field is missing or malformed; `errors` lists each one |
| 404 | `RESOURCE_NOT_FOUND` | Unknown dealership, customer, vehicle, service type or appointment |
| 409 | `SLOT_UNAVAILABLE` | No free bay or qualified technician for the whole job; see `missingResources` and `alternatives` |
| 409 | `VEHICLE_ALREADY_BOOKED` | The vehicle already has an overlapping confirmed appointment, at any dealership |
| 409 | `BOOKING_CONTENTION` | Rare: concurrent writes got in the way 3 times. Nothing was booked; retry with the same `Idempotency-Key` |
| 422 | `OUTSIDE_OPENING_HOURS`, `START_TIME_IN_PAST`, `BEYOND_BOOKING_HORIZON`, `START_TIME_NOT_ALIGNED` | The time breaks a scheduling rule |
| 422 | `VEHICLE_NOT_OWNED_BY_CUSTOMER`, `SERVICE_NOT_OFFERED` | Well-formed, but cannot be served |
| 422 | `IDEMPOTENCY_KEY_REUSED` | The same `Idempotency-Key` arrived with a different request |

Retrying a booking with the same `Idempotency-Key` returns the original appointment with
`Idempotent-Replayed: true`; it never books twice.

## How double-booking is prevented

1. **Queue the bookings that compete.** Each booking attempt is one transaction, and it starts by taking two
   PostgreSQL advisory locks: one for the dealership's local day and one for the vehicle
   (`pg_advisory_xact_lock(kind, hashtext(key))`). Requests that could compete for the same bays, technicians
   or car wait for each other, whichever replica they reach; all others run in parallel. PostgreSQL releases the
   locks when the transaction ends, even if the replica dies.
2. **Check and allocate under the locks.** The service loads the dealership's day (active bays, active
   technicians with their skills, confirmed bookings), picks the qualified technician with the fewest booked
   minutes and the first free bay, and inserts the appointment. Every competing booking has committed by then, so
   the choice is current.
3. **Let PostgreSQL have the final word.** Three exclusion constraints reject any confirmed appointment that
   overlaps another for the same bay, technician or vehicle:
   `EXCLUDE USING gist (service_bay_id WITH =, tstzrange(start_time, end_time, '[)') WITH &&) WHERE (status = 'CONFIRMED')`.
   This holds for any writer, including one that skips the locks, such as an older replica during a deploy or
   someone with `psql`.
4. **Retry what is left.** A constraint conflict (`23P01`, `23505`), a deadlock (`40P01`) or a wait of more than
   2 seconds for a lock (`55P03`) rolls the attempt back, and it is repeated from a fresh read. After 3 attempts
   the client gets 409 `BOOKING_CONTENTION` and can retry safely with the same `Idempotency-Key`.

Ranges are half-open, so a 10:00–11:00 job and an 11:00–12:00 job can share a bay. Cancelled rows fall outside
the constraints, so cancelling frees the bay and technician at once.

The first version had only steps 2 to 4. Under a burst, every request read the same free bay, so most of them
collided, and colliding inserts can deadlock. The locks cost little: a booking holds them for a few milliseconds,
and only requests for the same workshop day or the same car ever wait. The design document compares this with
optimistic retries alone, `SELECT … FOR UPDATE` and SERIALIZABLE isolation.

## Demo data

Loaded by Flyway from `src/main/resources/db/demo` in every profile except `prod` and the tests. All people,
VINs and phone numbers are fictional.

| | ID | Details |
|---|---|---|
| Riverside Motors | `d1000000-0000-0000-0000-000000000001` | Europe/London; Mon–Fri 08:00–18:00, Sat 08:00–13:00; Bays 1–3 |
| Harbourside Autos | `d1000000-0000-0000-0000-000000000002` | Europe/Berlin; Mon–Fri 07:30–17:00; Bays A and B |
| Alex Morgan | `c1000000-0000-0000-0000-000000000001` | VW Golf `e1000000-…-0001`, Nissan Leaf `e1000000-…-0002` |
| Sam Taylor | `c1000000-0000-0000-0000-000000000002` | Ford Focus `e1000000-…-0003` |
| Jordan Lee | `c1000000-0000-0000-0000-000000000003` | Tesla Model 3 `e1000000-…-0004` |

| Service type | Minutes | Required skill | Riverside technicians with it | Harbourside technicians with it |
|---|---|---|---|---|
| `OIL_CHANGE` | 60 | GENERAL_SERVICE | Ava Patel, Ben Carter, Chloe Nguyen | Lena Fischer, Marco Rossi |
| `BRAKE_INSPECTION` | 45 | GENERAL_SERVICE | Ava Patel, Ben Carter, Chloe Nguyen | Lena Fischer, Marco Rossi |
| `ANNUAL_SERVICE` | 180 | GENERAL_SERVICE | Ava Patel, Ben Carter, Chloe Nguyen | Lena Fischer, Marco Rossi |
| `TYRE_REPLACEMENT` | 90 | TYRES | Ben Carter, Dev Sharma | Lena Fischer |
| `DIAGNOSTIC_CHECK` | 60 | DIAGNOSTICS | Ava Patel, Chloe Nguyen | Lena Fischer |
| `EV_BATTERY_CHECK` | 120 | EV_HIGH_VOLTAGE | Chloe Nguyen | Marco Rossi |

## Configuration

| Environment variable | Default | Meaning |
|---|---|---|
| `PORT` | `8080` | HTTP port |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | `jdbc:postgresql://localhost:5432/scheduler`, `scheduler`, `scheduler` | Database connection |
| `DB_POOL_SIZE` | `10` | Connection pool size per replica |
| `TRACING_SAMPLING_PROBABILITY` | `1.0` (`0.1` in `prod`) | Share of requests traced |
| `TRACING_EXPORT_ENABLED`, `OTLP_TRACING_ENDPOINT` | `false`, `http://localhost:4318/v1/traces` | Send spans to an OpenTelemetry collector |

The scheduling rules are properties under `scheduler.*`: `slot-minutes` (15), `booking-horizon-days` (90),
`max-booking-attempts` (3), `alternatives-limit` (5) and `alternatives-search-days` (14). Profiles: `local` gives
plain-text logs; `prod` drops the demo data and samples 10% of traces.

## Observability

- **Logs:** structured JSON (ECS) on stdout. Each booking writes one event, `booking.confirmed`,
  `booking.refused`, `booking.replayed` or `appointment.cancelled`, with the dealership, service type, reason
  code, attempts and the `traceId` and `spanId`. No customer names, emails or phone numbers are logged.
- **Metrics** at `/actuator/prometheus`: `scheduler_bookings_total{outcome, reason}`,
  `scheduler_booking_duration_seconds` (a histogram, so p95 and p99 can be computed across replicas) and
  `scheduler_booking_conflict_retries_total`, plus HTTP, JVM and connection-pool metrics.
- **Traces:** a span per request and per booking attempt (`scheduler.booking.attempt`), with W3C trace context.
  Export over OTLP with `TRACING_EXPORT_ENABLED=true`. The same `traceId` is in every log line and error body.
- **Health:** `/actuator/health/liveness` and `/actuator/health/readiness` (which checks the database).

A refused booking, as logged:

```json
{"@timestamp":"2026-12-15T14:54:28.989191Z","log":{"level":"INFO","logger":"com.keyloop.assessment.scheduler.application.BookingService"},"message":"Booking refused at dealership d1000000-0000-0000-0000-000000000001 for OIL_CHANGE: SLOT_UNAVAILABLE","traceId":"2da6d5877ab015b57de62bd2d314a224","spanId":"2aff76aa6e263995","event":"booking.refused","dealershipId":"d1000000-0000-0000-0000-000000000001","serviceType":"OIL_CHANGE","reason":"SLOT_UNAVAILABLE","service":{"name":"unified-service-scheduler"},"ecs":{"version":"8.11"}}
```

## Project layout

```text
src/main/java/com/keyloop/assessment/scheduler/
  api/           REST controllers, request and response types, problem+json error mapping
  application/   use cases: booking (transactions, retries, metrics), availability, queries
  domain/        scheduling rules in plain Java: time slots, opening hours, booking policy, allocation
  persistence/   JPA entities and repositories, the booking locks, and classifying PostgreSQL errors
  config/        scheduling properties, clock, OpenAPI metadata
src/main/resources/db/migration/   Flyway schema, including the exclusion constraints
src/main/resources/db/demo/        demo data
src/test/java/                     unit and integration tests, and LocalSchedulerApplication (the no-Docker launcher)
docs/                              system design and OpenAPI contract
scripts/demo.sh                    cURL tour
```

## Assumptions and limitations

The design document lists the assumptions behind every open point in the brief (A1–A10). The main ones are:
opening hours are weekly, in each dealership's own time zone; technicians are available whenever the dealership is
open unless booked; any bay can host any service; a technician is qualified by holding the one skill a service
type requires; durations are fixed; start times sit on a 15-minute grid, up to 90 days ahead.

Not built, deliberately, for this MVP:

- No authentication: it is assumed to sit at the API gateway (JWT), and the service would add per-dealership
  authorisation.
- No technician shifts, breaks or absences, and no specialised bays. Both would plug into the same availability
  check.
- A job must fit inside one day's opening hours. There is no rescheduling endpoint: cancel and book again.
- Customers, vehicles, bays and technicians are seeded reference data with no management API; in production they
  would be synchronised from the DMS and CRM.
- Idempotency keys never expire.

## AI Collaboration Narrative

**Strategy.** This project was built with **Claude Code**, Anthropic's coding agent, using the Claude Opus 5.5
model inside VS Code. I gave it the challenge brief and asked it to choose a scenario, write a brief system design,
and implement the backend or the frontend. Claude read the brief and chose the backend for Scenario A, because that
scenario has the hardest correctness problem (two people booking the last slot at the same moment). It wrote the
design document before any code, then the code, tests and scripts, compiling and running the tests as it went and
fixing what failed.

**Verification over trust.** AI-written code reads as confidently when it is wrong as when it is right, so
nothing was accepted because it looked plausible. The design's central claims are each backed by a test
against real PostgreSQL: the constraint tests insert overlapping rows directly, the concurrency tests fire bursts
of simultaneous requests, and the race tests stage races deterministically, rather than hoping one happens. The service was
then run as a reviewer would run it, with the cURL tour, checking the logs, metrics, Swagger UI and trace ids by
hand. Library details that change between versions were checked against the actual jars rather than taken from
memory: Spring Boot 4 property names, the Jackson 3 packages, and APIs removed in Spring Framework 7. Finally, a
second Claude agent reviewed the code independently, without the first one's reasoning.

**What that verification caught.** These are real defects in the AI's first drafts:

- **A time-zone bug.** The Hibernate setting `hibernate.jdbc.time_zone=UTC` made opening hours stored as 08:00
  read back as 16:00. It converts `time` columns through `java.sql.Time` with the JVM's 1970 offset, which on
  the build machine (Vietnam, UTC+8 in 1970) shifted them by 8 hours. The first integration test caught it.
  The fix was to drop the setting, since `Instant`s are already stored as UTC. The tests now run in a
  UTC+05:45 time zone so that this class of bug keeps failing loudly.
- **Validation errors lost their error code and trace id.** For exceptions that carry their own problem body,
  Spring passes a null body to the exception handler's hook, so the enrichment was silently skipped. The tests
  caught it, and the handler now resolves the body first.
- **The OpenAPI contract described the error body wrongly.** It showed a nested `properties` map that never
  appears on the wire, which would have misled client teams. It now documents the real shape as `Problem`.
- **Unstable JSON.** `missingResources` was serialised in unspecified order (`Set.copyOf`); it is now an
  `EnumSet`.
- **Wrong platform version.** A first draft of the tests used Java 21 APIs although the project targets Java
  17, and a Spring Framework 7 API that no longer exists.
- **The cURL tour stopped at the first 409** under `set -e`. Running it found this.

**What the independent review caught.** The reviewing agent found these in code that had passed all 103 tests at
the time, and confirmed most of them by running them:

- **Bursts broke the concurrency design.** Conflicting inserts can deadlock in PostgreSQL, and a deadlock
  (`40P01`) was not retried, so it reached the client as a 500: 22 of 64 requests in the reviewer's burst test.
  Separately, every request in a burst picked the same free bay, so over five rounds of 6 customers for 6 free
  bays, 2 of the 30 were refused while bays stood empty. Retrying deadlocks would not fix that, so bookings now
  queue on the locks described above. To check that the new tests would catch a regression, Claude ran them
  once with deadlocks retried but the locks removed. Only 1 of the 6 customers was booked: 4 were refused with
  `BOOKING_CONTENTION` and 1 hit the 5-second statement timeout. With the locks, all 6 are booked and none
  retries.
- **A client retry could be refused.** If the original request committed while its retry was halfway through
  reading, the retry saw the booking but not its `Idempotency-Key`, and answered 409. Under the locks, the
  retry waits for the original and returns it. A test pauses the original mid-booking to prove this.
- **Smaller defects:**
  - a NUL character in `notes` caused a 500; it is now a 400;
  - the alternatives offered with a 409 could overlap the vehicle's own booking elsewhere;
  - the retry counter also counted the final failure, which is not retried;
  - one allocation test would have passed even if the code ignored technicians' workload.

**How the final quality was ensured.** The finished code passed these checks:

- 113 tests run against a real PostgreSQL 18, in a UTC+05:45 time zone so that time-zone mistakes fail the build;
- the concurrency tests were run once with the locks removed and failed, which shows they guard the design; with
  the locks they passed 4 more runs in a row;
- a contract test fails if the API drifts from `docs/openapi.json`;
- the service was run end to end with the cURL tour, checking responses, logs, metrics and trace ids;
- a clean copy of exactly the files in this repository was built and tested from scratch.

**Where the AI helped most:** turning an open brief into explicit assumptions, laying out the concurrency
options (application check, row locks, advisory locks, SERIALIZABLE, exclusion constraints) with their
trade-offs, and reviewing its own work with a fresh agent. It also
helped with the repetitive work: DTOs, error mapping, test fixtures and documentation. **Where judgement mattered
most:** choosing to make the database, not the application, the authority on conflicts; insisting that the
tests use real PostgreSQL and staged races rather than mocks; and, after the review, changing the concurrency
design instead of only patching the deadlock.
