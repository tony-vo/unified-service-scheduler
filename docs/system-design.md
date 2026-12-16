# Keyloop coding challenge: system design

15 December 2026 · Duy Vo Thanh

> The diagrams are drawn in Mermaid, which GitHub and GitLab render.

## Overview

The service books a workshop appointment only when a service bay and a qualified technician are both free for the
whole job, and the database guarantees neither is ever double-booked. It covers **Scenario A, the Unified Service
Scheduler** (Ownership domain). The backend is built as a REST API on PostgreSQL; the frontend is stubbed with an
OpenAPI contract, Swagger UI and cURL scripts.

Scenario A was chosen because it has the hardest correctness problem of the four: two people booking the last free
slot at the same moment must never both succeed.

### Assumptions

The brief leaves these points open. Each is a deliberate MVP choice.

| # | Assumption | Why |
| --- | --- | --- |
| A1 | Each dealership has weekly opening hours in its own time zone. A job must start and end inside one day's opening window. | Matches how workshops plan their day |
| A2 | Technicians are available whenever the dealership is open, unless already booked. | Rota data is out of scope; shifts can join the same check later |
| A3 | Any active bay can host any service. | Most bays are general-purpose lifts; EV or alignment bays can be matched like skills later |
| A4 | A technician is qualified if they hold the one skill the service type requires. | Simple to check and to audit |
| A5 | Each service type has a fixed duration, and the bay and technician are held for all of it. | Workshops quote standard labour times |
| A6 | Start times fall on a 15-minute grid, in the future, at most 90 days ahead. | Keeps slot lists short and readable |
| A7 | Customers and vehicles are mastered in the DMS or CRM. The scheduler keeps a reference copy (seeded for the demo) and checks the vehicle belongs to the customer. | Keeps this service focused on scheduling |
| A8 | A vehicle cannot have two overlapping confirmed appointments. | A car cannot be in two bays at once |
| A9 | Authentication sits at the API gateway; the MVP API is open. | Keeps the demo runnable; JWT checks are a standard add-on |
| A10 | Times travel as ISO-8601 with an offset and are stored in UTC. | Avoids daylight-saving errors |

## Requirements

The service must meet the brief's three acceptance criteria and stay correct when several clients book at once.

| ID | Requirement | How it is met |
| --- | --- | --- |
| F1 | Request an appointment for a vehicle, service type and dealership at a desired time | `POST /api/v1/appointments` |
| F2 | Before confirming, check that a service bay and a qualified technician are both free for the whole duration | Overlap check inside one transaction, enforced again by PostgreSQL exclusion constraints |
| F3 | Persist a confirmed appointment linking customer, vehicle, technician and bay | `appointment` row with foreign keys to all four |
| F4 | Show free start times before booking (added) | `GET /api/v1/dealerships/{id}/availability` |
| F5 | Cancel a booking to release its bay and technician (added) | `POST /api/v1/appointments/{id}/cancel` |

The brief sets no non-functional targets, so these are assumed:

| Quality | Target |
| --- | --- |
| Correctness | Zero double-bookings of a bay, technician or vehicle, including under concurrent requests |
| Latency | p95 below 300 ms for a booking and below 200 ms for an availability query |
| Volume | 1,000 dealerships × 60 bookings a day = 60,000 bookings a day, with peaks near 20 bookings a second |
| Availability | 99.9% a month for the API |
| Retry safety | A retried request with the same `Idempotency-Key` never creates a second booking |

## Architecture

One stateless Spring Boot service owns scheduling, and PostgreSQL is the single place where booking conflicts are
settled. Replicas therefore scale out with no coordination between them.

```mermaid
flowchart TB
    clients["Clients (stubbed)<br/>customer app, service-advisor screen<br/>here: OpenAPI contract, Swagger UI, cURL"]
    gateway["API gateway and load balancer<br/>TLS, JWT validation, rate limits (production)"]
    subgraph replicas["Scheduler service: stateless replicas"]
        api["REST API layer<br/>validation, problem+json, Idempotency-Key"]
        app["Booking and availability services<br/>one transaction per attempt,<br/>locks per workshop day and vehicle"]
        domain["Scheduling domain, plain Java<br/>opening hours, overlap, slot search, allocation"]
        persistence["Persistence<br/>Spring Data JPA, Flyway"]
        api --> app
        app --> domain
        app --> persistence
    end
    db[("PostgreSQL 18<br/>advisory locks queue competing bookings<br/>exclusion constraints: no overlap<br/>per bay, technician and vehicle")]
    obs["Observability<br/>JSON logs, Prometheus metrics, OTLP traces"]
    clients --> gateway --> api
    persistence --> db
    replicas -. "logs, metrics, traces" .-> obs
```

Requests flow top to bottom. PostgreSQL both queues competing bookings and decides whether two collide, so any replica
can serve any request.

| Component | Role |
| --- | --- |
| Clients (stubbed) | Customer self-service app and service-advisor screen. This repo ships an OpenAPI contract, Swagger UI and cURL scripts in their place. |
| API gateway and load balancer | TLS termination, OAuth2/JWT validation, rate limiting and routing to healthy replicas. Production only. |
| REST API layer | Controllers, Bean Validation, RFC 9457 problem+json errors and `Idempotency-Key` handling. |
| Booking and availability services | Run each booking attempt in one transaction that first takes PostgreSQL advisory locks on the workshop day and the vehicle, so competing requests queue instead of racing. Retry the rare conflict PostgreSQL still reports. |
| Scheduling domain | Opening hours, interval overlap, slot search and allocation rules, in plain Java with no framework, so it is unit-tested on its own. |
| Persistence | Spring Data JPA repositories and Flyway migrations, including the exclusion constraints. |
| PostgreSQL | System of record for dealerships, bays, technicians, skills, customers, vehicles and appointments. Exclusion constraints reject overlapping bookings per bay, technician and vehicle. |
| Observability | JSON logs carrying trace IDs, Prometheus metrics and OpenTelemetry traces over OTLP. |

## Data model

Nine tables hold the data; the `appointment` table carries the rule that matters, as database constraints rather
than application code.

| Table | Key columns | Notes |
| --- | --- | --- |
| `dealership` | id, name, time_zone | IANA zone, e.g. Europe/London |
| `opening_hours` | dealership_id, day_of_week, opens_at, closes_at | One row per open day; no row means closed |
| `service_bay` | id, dealership_id, name, active | Unique name per dealership |
| `technician` | id, dealership_id, name, active | |
| `technician_skill` | technician_id, skill | A technician holds one or more skills |
| `service_type` | code, name, duration_minutes, required_skill | e.g. OIL_CHANGE, 60 minutes, GENERAL_SERVICE |
| `customer` | id, name, email, phone | Reference copy from the CRM |
| `vehicle` | id, customer_id, vin, make, model, model_year | VIN is unique |
| `appointment` | id, dealership_id, customer_id, vehicle_id, service_type_code, technician_id, service_bay_id, start_time, end_time, status, idempotency_key, version | Constraints below |

Three exclusion constraints make a double-booking impossible to store, whatever the application does:

```sql
CONSTRAINT appointment_bay_no_overlap EXCLUDE USING gist (
  service_bay_id WITH =, tstzrange(start_time, end_time, '[)') WITH &&
) WHERE (status = 'CONFIRMED'),
CONSTRAINT appointment_technician_no_overlap EXCLUDE USING gist (
  technician_id WITH =, tstzrange(start_time, end_time, '[)') WITH &&
) WHERE (status = 'CONFIRMED'),
CONSTRAINT appointment_vehicle_no_overlap EXCLUDE USING gist (
  vehicle_id WITH =, tstzrange(start_time, end_time, '[)') WITH &&
) WHERE (status = 'CONFIRMED')
```

Ranges are half-open, so a 10:00–11:00 job and an 11:00–12:00 job can share a bay. Cancelled rows fall outside the
constraints, so cancelling frees the bay and technician at once. `idempotency_key` is unique, and `version` is kept
for optimistic locking once appointments can be edited. Cancelling is a single conditional update that only changes
a confirmed row, so two concurrent cancels are safe.

## API design

Seven REST endpoints sit under `/api/v1`. Every error is RFC 9457 problem+json with a stable `code` and the
request's `traceId`. The full contract is [openapi.json](openapi.json).

| Method and path | Purpose | Success | Errors |
| --- | --- | --- | --- |
| `GET /service-types` | Service catalogue: duration and required skill | 200 | |
| `GET /dealerships` | Dealerships with time zone and opening hours | 200 | |
| `GET /dealerships/{id}/availability?serviceType=&date=` | Start times when a bay and a qualified technician are both free for the whole job | 200 | 400, 404, 422 |
| `POST /appointments` | Check, allocate and confirm a booking | 201 + `Location` | 400, 404, 409, 422 |
| `GET /appointments/{id}` | One appointment | 200 | 404 |
| `GET /dealerships/{id}/appointments?date=` | The dealership's day sheet | 200 | 404 |
| `POST /appointments/{id}/cancel` | Cancel and free the bay and technician | 200 | 404 |

A booking request names the vehicle, service, dealership and time. The service picks the technician and bay and
returns them in the 201 response.

```http
POST /api/v1/appointments
Idempotency-Key: 9b2f4c1e-7d1a-4c55-a1e2-3f0c8d7b6a10
Content-Type: application/json

{
  "dealershipId": "d1000000-0000-0000-0000-000000000001",
  "customerId": "c1000000-0000-0000-0000-000000000001",
  "vehicleId": "e1000000-0000-0000-0000-000000000001",
  "serviceTypeCode": "OIL_CHANGE",
  "startTime": "2027-01-12T10:00:00Z"
}
```

| Status | `code` | When |
| --- | --- | --- |
| 400 | VALIDATION_FAILED | A field is missing or malformed |
| 404 | RESOURCE_NOT_FOUND | Unknown dealership, customer, vehicle, service type or appointment |
| 409 | SLOT_UNAVAILABLE | No free bay or qualified technician; `alternatives` lists the next free start times |
| 409 | VEHICLE_ALREADY_BOOKED | The vehicle already has an overlapping confirmed appointment |
| 409 | BOOKING_CONTENTION | Rare: concurrent writes got in the way 3 times. Nothing was booked, so a retry with the same key is safe |
| 422 | OUTSIDE_OPENING_HOURS, START_TIME_IN_PAST, BEYOND_BOOKING_HORIZON, START_TIME_NOT_ALIGNED | The time breaks a scheduling rule (A1, A6) |
| 422 | VEHICLE_NOT_OWNED_BY_CUSTOMER, SERVICE_NOT_OFFERED | The request is well-formed but cannot be served |
| 422 | IDEMPOTENCY_KEY_REUSED | The same key arrived with a different body |

## Data flow

Every booking first waits for competing bookings, then is checked by the service inside a transaction and again by
PostgreSQL at insert.

```mermaid
flowchart TD
    request["POST /api/v1/appointments"] --> key{"Idempotency-Key<br/>seen before?"}
    key -- "same request" --> replay["201 with the original appointment<br/>Idempotent-Replayed: true"]
    key -- "different request" --> reused["422 IDEMPOTENCY_KEY_REUSED"]
    key -- "no" --> resolve["Resolve dealership, service type<br/>and the vehicle's owner"]
    resolve -- "unknown" --> notfound["404 RESOURCE_NOT_FOUND"]
    resolve --> rules{"Time rules: future, within 90 days,<br/>15-minute grid, inside opening hours"}
    rules -- "broken" --> rule422["422 with the rule's code"]
    rules -- "met" --> lock["New transaction: lock the dealership's day<br/>and the vehicle; competing bookings wait"]
    lock --> attempt["Key committed meanwhile? Vehicle free?<br/>Load the day's bays, technicians and bookings; allocate"]
    attempt -- "same key committed" --> replay
    attempt -- "vehicle busy" --> vehicle409["409 VEHICLE_ALREADY_BOOKED"]
    attempt -- "nothing free" --> slot409["409 SLOT_UNAVAILABLE<br/>with missingResources and alternatives"]
    attempt -- "allocated" --> insert["INSERT appointment"]
    insert -- "committed" --> created["201 Created<br/>with the technician and bay"]
    insert -- "conflict (23P01) or deadlock (40P01)" --> again{"Fewer than<br/>3 attempts?"}
    lock -- "waited over 2 s (55P03)" --> again
    again -- "yes: retry from a fresh read" --> lock
    again -- "no" --> contention["409 BOOKING_CONTENTION<br/>nothing booked; safe to retry with the same key"]
```

Competing bookings wait for the lock, so bookings through the service never collide at insert. A conflict from any
other writer rolls back and retries; after three attempts the client receives 409 BOOKING_CONTENTION.

**Availability search** loads the dealership's bays, qualified technicians and that day's bookings in one pass. It
then walks the 15-minute grid in memory: a start time is offered when at least one bay and one qualified technician
are free for the whole duration. The result is a snapshot with no hold, so the booking repeats every check.

**Allocation** picks the qualified technician with the fewest booked minutes that day, which spreads work across the
team, then the first free bay by name.

### Concurrency strategy

Per-day and per-vehicle advisory locks were chosen, with the exclusion constraints behind them. Competing bookings
wait their turn instead of colliding, and all other bookings run in parallel.

| Option | Verdict |
| --- | --- |
| Check in the application only | Rejected: two replicas can both see the slot as free and both insert |
| Exclusion constraints and retry alone | Rejected after testing: in a burst every request picks the same free bay, colliding inserts can deadlock, and requests were refused while bays stood free |
| `SELECT … FOR UPDATE` on bays and technicians | Correct, but it locks every bay and technician row a request reads, so a dealership's bookings queue whatever their day |
| SERIALIZABLE isolation | Correct, but it aborts transactions under load, so a burst still ends in retries |
| Advisory locks per workshop day and per vehicle, plus the constraints (chosen) | Only bookings for the same dealership day or the same vehicle wait, each for one short transaction. The constraints still refuse any overlap from any writer, and the rare leftover conflict retries, at most 3 attempts |

The locks live in PostgreSQL (`pg_advisory_xact_lock`), so they hold across replicas, and they end with the
transaction, so a crashed replica cannot leave one behind. Their keys are hashed, so two unrelated keys can share a
lock; that only makes those two bookings wait for each other.

## Technology choices

The stack is mainstream and boring on purpose; the one deciding choice is PostgreSQL, because its exclusion
constraints enforce the no-overlap rule.

| Technology | Role | Why |
| --- | --- | --- |
| Java 17, Spring Boot 4.2 | Service runtime | LTS Java. Spring covers REST, validation, transactions, health and metrics with little code. 4.2 is the current Boot release. |
| PostgreSQL 18 | Database | ACID transactions. Range types and exclusion constraints (via `btree_gist`) enforce no overlap, and advisory locks queue competing bookings. Runs managed on Amazon RDS or Aurora. |
| Spring Data JPA (Hibernate) | Data access | Quick to write; the overlap queries stay explicit JPQL. |
| Flyway | Schema migrations | Versioned SQL in Git, applied at startup and in CI, constraints included. |
| springdoc-openapi | API contract | OpenAPI 3 spec and Swagger UI generated from the code, so the contract never drifts. It is the frontend stub. |
| Micrometer, Prometheus, OpenTelemetry | Observability | Vendor-neutral metrics and traces; the backend can change without code changes. |
| JUnit, AssertJ, MockMvc, embedded PostgreSQL (Zonky) | Tests | Tests run on real PostgreSQL 18 binaries without Docker, so the constraints are tested too. |
| Maven Wrapper, Docker Compose | Build and run | Reproducible build with no local Maven install; Compose runs PostgreSQL as in production. |

Alternatives considered: MongoDB has no equivalent of exclusion constraints, so overlap safety would rest on
application locks. An H2 in-memory database would speed up tests but cannot run the constraints, so it would hide
the most important behaviour.

## Non-functional design

The service holds no state between requests, so it scales by adding replicas; correctness rests on the database,
and every request can be traced end to end.

| Concern | Approach |
| --- | --- |
| Scalability | Stateless replicas behind the load balancer. Only bookings for the same dealership and day, or the same vehicle, wait for each other. Reads can move to replicas, and appointments can be partitioned by month as volume grows. |
| Performance | Index on (dealership_id, start_time); the GiST indexes behind the constraints serve overlap checks. A booking runs a handful of indexed queries. |
| Reliability | Advisory locks queue competing bookings; database constraints are the last line of defence; `Idempotency-Key` makes client retries safe; the rare conflict retries at most 3 times; connection, statement (5 s) and lock-wait (2 s) timeouts; liveness and readiness probes; graceful shutdown. |
| Security | Production adds JWT validation at the gateway and in the service (Spring Security resource server), scoped per dealership. Bean Validation on all input, no personal data in logs, a least-privilege database user and TLS throughout. |
| Maintainability | Layers run API → application → domain → persistence. The domain has no framework imports; the schema lives in Flyway; the OpenAPI spec is generated from code. |

### Observability

| Signal | Tooling | What is captured |
| --- | --- | --- |
| Logs | Logback structured JSON (ECS) on stdout | One INFO event per booking outcome with dealership, service type, outcome and reason code. Trace and span IDs on every line. No customer names, emails or phone numbers. |
| Metrics | Micrometer to Prometheus at `/actuator/prometheus` | `scheduler.bookings` counter by outcome, `scheduler.booking.duration` timer (p50, p95, p99), `scheduler.booking.conflict.retries` counter, plus HTTP, JVM and connection-pool metrics. |
| Traces | Micrometer Tracing with OpenTelemetry, exported over OTLP | A span per request and per booking attempt. W3C `traceparent` is propagated, and the trace ID is returned in every error body. |
| Health | Spring Boot Actuator | `/actuator/health/liveness` and `/actuator/health/readiness`, which includes a database check, for Kubernetes probes. |

Alerts fire when 5xx responses exceed 1% for 5 minutes, booking p95 exceeds 500 ms, conflict retries rise above a
trickle (with the locks, retries mean lock waits are timing out or something writes around the locks), or the
connection pool passes 80% use.

## Testing, limitations and future work

113 automated tests run in about 40 seconds against a real PostgreSQL 18 that the build starts itself, so the
constraints and locks are exercised, not mocked. Tests run the JVM in a UTC+05:45 time zone, so code that leans on the
machine's zone fails in the build.

| Level | Tests | What they show |
| --- | --- | --- |
| Unit, no Spring | 54 | Half-open overlaps, opening hours across daylight saving, the time rules, least-loaded allocation, and which PostgreSQL errors are retried |
| API over HTTP | 41 | Every acceptance criterion; every error code with its trace ID; idempotent replays; every listed start time can be booked |
| Database | 8 | Overlapping rows written with plain SQL are refused; only bookings for the same workshop day or vehicle wait for each other; the demo data loads |
| Concurrency | 7 | Bursts of up to 12 requests never double-book or refuse free capacity; staged races retry or end in BOOKING_CONTENTION; a same-key retry gets the original |
| Contract and operations | 3 | The live API matches the published OpenAPI file; health probes and booking metrics |

The concurrency tests were also run with the locks removed. The six-bay burst, the four-dealership vehicle test and
the same-key retry test then failed, so these tests guard the design. With the locks, they passed in 4 more runs in a
row.

**Limitations**

- No load test was run, so throughput and the 2-second lock wait are unmeasured at scale.
- The Docker Compose setup was written but not run, as the build machine had no Docker. Everything else ran on the
  embedded PostgreSQL 18.
- Not built: authentication, technician shifts and absences, specialised bays, jobs longer than a day, rescheduling,
  and expiry of idempotency keys.

**Future work**

1. Authentication: JWT validation at the gateway and per-dealership authorisation in the service.
2. A load test of a busy workshop day, for example with k6 or Gatling, to size the connection pool and the lock wait.
3. Technician shifts, breaks and absences, and bays limited to certain services, as more inputs to the same
   availability check.
4. Rescheduling as one operation, and jobs that span more than one day.
5. Expiry of idempotency keys after a set period, such as 24 hours.
6. Customers, vehicles, bays and technicians synchronised from the DMS and CRM instead of seed data.

## How GenAI assisted the design

Claude, Anthropic's model, drafted this design as a coding agent in Claude Code. Each of the design's central claims
was then checked against running code and by a second, independent agent; what those checks changed is listed below.

**What the AI did in the design phase**

- Compared the four scenarios and chose A, the only one with a real concurrency problem.
- Turned the brief's open points into assumptions A1–A10 and the non-functional targets.
- Laid out four ways to prevent double-booking, with their trade-offs: an application check, row locks, SERIALIZABLE
  isolation and exclusion constraints.
- Listed the edge cases to design for: back-to-back jobs, daylight-saving changes, retried requests, one vehicle at
  two dealerships, and two requests for the last slot.
- Drew the architecture and booking-flow diagrams and drafted the API and its error model.

**How its output was checked**

| Design claim | Evidence |
| --- | --- |
| No bay, technician or vehicle is double-booked, even under concurrent requests | 12 simultaneous requests for 2 bays and 2 technicians: exactly 2 confirmed. 6 for 6 free bays: all booked, none retried. One vehicle requested 8 times at once, or at 4 dealerships at once: booked once |
| Competing bookings queue, and PostgreSQL has the final word | A rival that skips the locks commits between the service's read and its insert: the constraint fires and the retry takes the next free bay and technician. With the locks removed, the burst tests fail |
| The constraints hold whoever writes the rows | Overlapping rows inserted with plain SQL are refused |
| Opening hours are local time and safe across daylight saving | Unit tests across the London clock change and on a UTC+05:45 slot grid |
| Every error carries a code and a trace ID | Every 4xx test asserts both; they were checked again on the running service |

**What the checks changed**

- A time-zone setting the AI had added to the data layer shifted opening hours by 8 hours on the build machine. A test
  caught it; the setting was removed, and the tests now run in a UTC+05:45 zone.
- This document said `version` protected cancellation. The code uses a conditional update instead, so the text was
  corrected.
- The readiness probe was described as checking the database, which Spring Boot does not do by default. The
  configuration now matches, and a test asserts it.
- The generated API contract showed an error body shape that never appears on the wire. It now documents the real one.
- A second Claude agent reviewed the code independently. It found that bursts broke the first concurrency design:
  colliding inserts deadlocked into 500s (22 of 64 requests in its test), and every request chose the same free bay,
  so some were refused while bays stood free. Bookings now queue on the advisory locks described above.
- The same review found smaller defects, each now covered by a test: a client retry could be refused, a NUL character
  in notes caused a 500, alternatives could clash with the vehicle's other booking, and one allocation test passed
  whatever the workload.
