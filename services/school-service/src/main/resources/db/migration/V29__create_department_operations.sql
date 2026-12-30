-- Work requests and planned sessions for sports, labs, music, maintenance and housekeeping.
CREATE TABLE department_requests (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    department VARCHAR(16) NOT NULL
        CHECK (department IN ('SPORTS','SCIENCE_LAB','COMPUTER_LAB','MUSIC','MAINTENANCE','HOUSEKEEPING')),
    title VARCHAR(160) NOT NULL CHECK (BTRIM(title) <> ''),
    details VARCHAR(1000),
    location VARCHAR(120) NOT NULL CHECK (BTRIM(location) <> ''),
    priority VARCHAR(8) NOT NULL DEFAULT 'NORMAL' CHECK (priority IN ('NORMAL','HIGH','URGENT')),
    status VARCHAR(12) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','IN_PROGRESS','RESOLVED','CANCELLED')),
    assigned_to VARCHAR(120),
    outcome VARCHAR(500),
    raised_by_user_id BIGINT NOT NULL,
    closed_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK ((status IN ('RESOLVED','CANCELLED')) = (closed_at IS NOT NULL)),
    CHECK (closed_at IS NULL OR outcome IS NOT NULL)
);
CREATE INDEX idx_department_requests_status ON department_requests(organization_id, department, status, id DESC);
CREATE INDEX idx_department_requests_raiser ON department_requests(organization_id, raised_by_user_id, id DESC);

CREATE TABLE department_sessions (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    department VARCHAR(16) NOT NULL
        CHECK (department IN ('SPORTS','SCIENCE_LAB','COMPUTER_LAB','MUSIC','MAINTENANCE','HOUSEKEEPING')),
    title VARCHAR(160) NOT NULL CHECK (BTRIM(title) <> ''),
    place VARCHAR(120) NOT NULL CHECK (BTRIM(place) <> ''),
    led_by VARCHAR(120),
    session_date DATE NOT NULL,
    starts_at TIME NOT NULL,
    ends_at TIME NOT NULL CHECK (ends_at > starts_at),
    status VARCHAR(12) NOT NULL DEFAULT 'PLANNED' CHECK (status IN ('PLANNED','COMPLETED','CANCELLED')),
    note VARCHAR(500),
    created_by_user_id BIGINT NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_department_sessions_date ON department_sessions(organization_id, department, session_date, starts_at);

-- Music and housekeeping stock use the same inventory.
ALTER TABLE inventory_items DROP CONSTRAINT inventory_items_category_check;
ALTER TABLE inventory_items ADD CONSTRAINT inventory_items_category_check CHECK (category IN
    ('LABORATORY','SPORTS','STATIONERY','IT','LIBRARY','FURNITURE','MAINTENANCE','MUSIC','CLEANING','OTHER'));
