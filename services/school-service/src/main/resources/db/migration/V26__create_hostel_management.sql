CREATE TABLE hostel_blocks (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    name VARCHAR(120) NOT NULL CHECK (BTRIM(name) <> ''),
    residents VARCHAR(8) NOT NULL CHECK (residents IN ('BOYS','GIRLS','MIXED')),
    warden_name VARCHAR(160) NOT NULL,
    warden_phone VARCHAR(20) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (id, organization_id)
);
CREATE UNIQUE INDEX uk_hostel_blocks_name ON hostel_blocks(organization_id, LOWER(name));

CREATE TABLE hostel_rooms (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    block_id BIGINT NOT NULL,
    room_number VARCHAR(24) NOT NULL CHECK (BTRIM(room_number) <> ''),
    floor VARCHAR(24),
    beds INTEGER NOT NULL CHECK (beds BETWEEN 1 AND 50),
    status VARCHAR(16) NOT NULL DEFAULT 'AVAILABLE' CHECK (status IN ('AVAILABLE','CLOSED')),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (id, organization_id),
    FOREIGN KEY (block_id, organization_id) REFERENCES hostel_blocks(id, organization_id)
);
CREATE UNIQUE INDEX uk_hostel_rooms_number ON hostel_rooms(block_id, LOWER(room_number));

CREATE TABLE hostel_allocations (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    room_id BIGINT NOT NULL,
    student_user_id BIGINT NOT NULL CHECK (student_user_id > 0),
    student_name VARCHAR(255) NOT NULL,
    allocated_on DATE NOT NULL,
    vacated_on DATE,
    created_by_user_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (id, organization_id),
    FOREIGN KEY (room_id, organization_id) REFERENCES hostel_rooms(id, organization_id),
    CHECK (vacated_on IS NULL OR vacated_on >= allocated_on)
);
CREATE UNIQUE INDEX uk_hostel_allocations_active
    ON hostel_allocations(organization_id, student_user_id) WHERE vacated_on IS NULL;
CREATE INDEX idx_hostel_allocations_room ON hostel_allocations(organization_id, room_id) WHERE vacated_on IS NULL;

CREATE TABLE hostel_outings (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    allocation_id BIGINT NOT NULL,
    reason VARCHAR(500) NOT NULL CHECK (BTRIM(reason) <> ''),
    left_at TIMESTAMPTZ NOT NULL,
    expected_return_at TIMESTAMPTZ NOT NULL,
    returned_at TIMESTAMPTZ,
    recorded_by_user_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (allocation_id, organization_id) REFERENCES hostel_allocations(id, organization_id),
    CHECK (expected_return_at > left_at),
    CHECK (returned_at IS NULL OR returned_at >= left_at)
);
CREATE UNIQUE INDEX uk_hostel_outings_open ON hostel_outings(allocation_id) WHERE returned_at IS NULL;
CREATE INDEX idx_hostel_outings_recent ON hostel_outings(organization_id, left_at DESC);
