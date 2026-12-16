-- Unified Service Scheduler: initial schema.
--
-- The rule that matters is enforced here, not only in application code: the exclusion constraints on
-- `appointment` make it impossible to store two overlapping confirmed bookings for the same service bay,
-- technician or vehicle, whichever service replica (or person with psql) writes them.

-- Lets a GiST index combine plain equality (uuid =) with range overlap (&&).
CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE dealership (
    id        uuid PRIMARY KEY,
    name      varchar(120) NOT NULL,
    time_zone varchar(64)  NOT NULL -- IANA zone, e.g. Europe/London
);

CREATE TABLE opening_hours (
    dealership_id uuid    NOT NULL REFERENCES dealership (id) ON DELETE CASCADE,
    day_of_week   integer NOT NULL CHECK (day_of_week BETWEEN 1 AND 7), -- ISO-8601: 1 = Monday
    opens_at      time    NOT NULL,
    closes_at     time    NOT NULL,
    PRIMARY KEY (dealership_id, day_of_week),
    CONSTRAINT opening_hours_order CHECK (closes_at > opens_at)
);

CREATE TABLE service_bay (
    id            uuid PRIMARY KEY,
    dealership_id uuid        NOT NULL REFERENCES dealership (id),
    name          varchar(60) NOT NULL,
    active        boolean     NOT NULL DEFAULT true,
    CONSTRAINT service_bay_name_uk UNIQUE (dealership_id, name),
    -- Target of the composite foreign key that keeps an appointment's bay in the appointment's dealership.
    CONSTRAINT service_bay_dealership_uk UNIQUE (id, dealership_id)
);

CREATE TABLE technician (
    id            uuid PRIMARY KEY,
    dealership_id uuid         NOT NULL REFERENCES dealership (id),
    name          varchar(120) NOT NULL,
    active        boolean      NOT NULL DEFAULT true,
    CONSTRAINT technician_dealership_uk UNIQUE (id, dealership_id)
);

CREATE INDEX technician_dealership_idx ON technician (dealership_id);

CREATE TABLE technician_skill (
    technician_id uuid        NOT NULL REFERENCES technician (id) ON DELETE CASCADE,
    skill         varchar(40) NOT NULL,
    PRIMARY KEY (technician_id, skill)
);

CREATE TABLE service_type (
    code             varchar(40)  PRIMARY KEY,
    name             varchar(120) NOT NULL,
    duration_minutes integer      NOT NULL CHECK (duration_minutes > 0),
    required_skill   varchar(40)  NOT NULL
);

CREATE TABLE customer (
    id    uuid PRIMARY KEY,
    name  varchar(120) NOT NULL,
    email varchar(254),
    phone varchar(40)
);

CREATE TABLE vehicle (
    id          uuid PRIMARY KEY,
    customer_id uuid        NOT NULL REFERENCES customer (id),
    vin         varchar(17) NOT NULL,
    make        varchar(60) NOT NULL,
    model       varchar(60) NOT NULL,
    model_year  integer,
    CONSTRAINT vehicle_vin_uk UNIQUE (vin),
    CONSTRAINT vehicle_vin_format CHECK (vin ~ '^[A-HJ-NPR-Z0-9]{17}$') -- 17 characters, never I, O or Q
);

CREATE INDEX vehicle_customer_idx ON vehicle (customer_id);

CREATE TABLE appointment (
    id                uuid PRIMARY KEY,
    dealership_id     uuid         NOT NULL REFERENCES dealership (id),
    customer_id       uuid         NOT NULL REFERENCES customer (id),
    vehicle_id        uuid         NOT NULL REFERENCES vehicle (id),
    service_type_code varchar(40)  NOT NULL REFERENCES service_type (code),
    technician_id     uuid         NOT NULL,
    service_bay_id    uuid         NOT NULL,
    start_time        timestamptz  NOT NULL,
    end_time          timestamptz  NOT NULL,
    status            varchar(16)  NOT NULL CHECK (status IN ('CONFIRMED', 'CANCELLED')),
    notes             varchar(500),
    idempotency_key   varchar(100),
    created_at        timestamptz  NOT NULL,
    updated_at        timestamptz  NOT NULL,
    version           bigint       NOT NULL DEFAULT 0,

    CONSTRAINT appointment_time_order CHECK (end_time > start_time),
    CONSTRAINT appointment_idempotency_key_uk UNIQUE (idempotency_key),

    -- The technician and the bay must belong to the dealership the appointment is at.
    CONSTRAINT appointment_technician_fk FOREIGN KEY (technician_id, dealership_id)
        REFERENCES technician (id, dealership_id),
    CONSTRAINT appointment_bay_fk FOREIGN KEY (service_bay_id, dealership_id)
        REFERENCES service_bay (id, dealership_id),

    -- No double-booking. Ranges are half-open [start, end), so back-to-back jobs do not collide, and
    -- cancelled rows are excluded, so cancelling frees the bay, technician and vehicle at once.
    CONSTRAINT appointment_bay_no_overlap EXCLUDE USING gist (
        service_bay_id WITH =, tstzrange(start_time, end_time, '[)') WITH &&
    ) WHERE (status = 'CONFIRMED'),
    CONSTRAINT appointment_technician_no_overlap EXCLUDE USING gist (
        technician_id WITH =, tstzrange(start_time, end_time, '[)') WITH &&
    ) WHERE (status = 'CONFIRMED'),
    CONSTRAINT appointment_vehicle_no_overlap EXCLUDE USING gist (
        vehicle_id WITH =, tstzrange(start_time, end_time, '[)') WITH &&
    ) WHERE (status = 'CONFIRMED')
);

-- Day sheets and availability reads scan one dealership's appointments by time.
CREATE INDEX appointment_dealership_start_idx ON appointment (dealership_id, start_time);
