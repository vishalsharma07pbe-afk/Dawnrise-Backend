CREATE TABLE visitors (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    visitor_name VARCHAR(160) NOT NULL CHECK (BTRIM(visitor_name) <> ''),
    phone VARCHAR(24) NOT NULL,
    purpose VARCHAR(200) NOT NULL CHECK (BTRIM(purpose) <> ''),
    meeting_with VARCHAR(160) NOT NULL CHECK (BTRIM(meeting_with) <> ''),
    badge_number VARCHAR(24),
    arrived_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    left_at TIMESTAMPTZ,
    recorded_by_user_id BIGINT NOT NULL,
    CHECK (left_at IS NULL OR left_at >= arrived_at)
);
CREATE INDEX idx_visitors_arrived ON visitors(organization_id, arrived_at DESC);
CREATE UNIQUE INDEX uk_visitors_badge_in_use ON visitors(organization_id, UPPER(badge_number))
    WHERE left_at IS NULL AND badge_number IS NOT NULL;
