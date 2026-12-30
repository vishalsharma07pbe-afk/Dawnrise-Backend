CREATE TABLE transport_vehicles (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    registration_number VARCHAR(24) NOT NULL CHECK (BTRIM(registration_number) <> ''),
    description VARCHAR(160),
    capacity INTEGER NOT NULL CHECK (capacity BETWEEN 1 AND 200),
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','MAINTENANCE','RETIRED')),
    insurance_expires_on DATE,
    fitness_expires_on DATE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (id, organization_id),
    UNIQUE (organization_id, registration_number)
);

CREATE TABLE transport_routes (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    code VARCHAR(24) NOT NULL CHECK (BTRIM(code) <> ''),
    name VARCHAR(120) NOT NULL CHECK (BTRIM(name) <> ''),
    vehicle_id BIGINT,
    driver_name VARCHAR(160) NOT NULL,
    driver_phone VARCHAR(20) NOT NULL,
    attendant_name VARCHAR(160),
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (id, organization_id),
    UNIQUE (organization_id, code),
    FOREIGN KEY (vehicle_id, organization_id) REFERENCES transport_vehicles(id, organization_id)
);

CREATE TABLE transport_stops (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    route_id BIGINT NOT NULL,
    position INTEGER NOT NULL CHECK (position > 0),
    name VARCHAR(160) NOT NULL CHECK (BTRIM(name) <> ''),
    pickup_time TIME NOT NULL,
    drop_time TIME NOT NULL,
    UNIQUE (id, route_id, organization_id),
    UNIQUE (route_id, position) DEFERRABLE INITIALLY DEFERRED,
    FOREIGN KEY (route_id, organization_id) REFERENCES transport_routes(id, organization_id)
);

CREATE TABLE transport_assignments (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    route_id BIGINT NOT NULL,
    stop_id BIGINT NOT NULL,
    student_user_id BIGINT NOT NULL CHECK (student_user_id > 0),
    student_name VARCHAR(255) NOT NULL,
    starts_on DATE NOT NULL,
    ended_on DATE,
    created_by_user_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (route_id, organization_id) REFERENCES transport_routes(id, organization_id),
    FOREIGN KEY (stop_id, route_id, organization_id) REFERENCES transport_stops(id, route_id, organization_id),
    CHECK (ended_on IS NULL OR ended_on >= starts_on)
);
CREATE UNIQUE INDEX uk_transport_assignments_active
    ON transport_assignments(organization_id, student_user_id) WHERE ended_on IS NULL;
CREATE INDEX idx_transport_assignments_route ON transport_assignments(organization_id, route_id) WHERE ended_on IS NULL;

CREATE TABLE transport_trips (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    route_id BIGINT NOT NULL,
    trip_date DATE NOT NULL,
    direction VARCHAR(8) NOT NULL CHECK (direction IN ('PICKUP','DROP')),
    status VARCHAR(16) NOT NULL DEFAULT 'RUNNING' CHECK (status IN ('RUNNING','COMPLETED','CANCELLED')),
    completed_stops INTEGER NOT NULL DEFAULT 0 CHECK (completed_stops >= 0),
    delay_minutes INTEGER NOT NULL DEFAULT 0 CHECK (delay_minutes BETWEEN 0 AND 600),
    note VARCHAR(500),
    version BIGINT NOT NULL DEFAULT 0,
    updated_by_user_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (organization_id, route_id, trip_date, direction),
    FOREIGN KEY (route_id, organization_id) REFERENCES transport_routes(id, organization_id)
);
