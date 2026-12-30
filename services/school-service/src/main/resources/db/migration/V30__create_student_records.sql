CREATE TABLE student_records (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    student_user_id BIGINT NOT NULL,
    student_name VARCHAR(320) NOT NULL,
    kind VARCHAR(16) NOT NULL CHECK (kind IN ('APPRECIATION','ACHIEVEMENT','CONCERN','DISCIPLINE')),
    title VARCHAR(160) NOT NULL CHECK (BTRIM(title) <> ''),
    details VARCHAR(1000),
    occurred_on DATE NOT NULL,
    shared_with_family BOOLEAN NOT NULL,
    status VARCHAR(12) NOT NULL CHECK (status IN ('RECORDED','OPEN','CLOSED','WITHDRAWN')),
    outcome VARCHAR(1000),
    recorded_by_user_id BIGINT NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK (status NOT IN ('CLOSED','WITHDRAWN') OR outcome IS NOT NULL),
    CHECK (kind = 'DISCIPLINE' OR status NOT IN ('OPEN','CLOSED'))
);
CREATE INDEX idx_student_records_student ON student_records(organization_id, student_user_id, occurred_on DESC, id DESC);
CREATE INDEX idx_student_records_kind ON student_records(organization_id, kind, status, id DESC);

-- Complaints, questions and suggestions from students and parents.
CREATE TABLE family_concerns (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    kind VARCHAR(12) NOT NULL CHECK (kind IN ('COMPLAINT','QUESTION','FEEDBACK')),
    subject VARCHAR(160) NOT NULL CHECK (BTRIM(subject) <> ''),
    message VARCHAR(2000) NOT NULL CHECK (BTRIM(message) <> ''),
    raised_by_user_id BIGINT NOT NULL,
    raised_by_name VARCHAR(320) NOT NULL,
    status VARCHAR(10) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','ANSWERED')),
    reply VARCHAR(2000),
    replied_by_user_id BIGINT,
    replied_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK ((status = 'ANSWERED') = (reply IS NOT NULL AND replied_by_user_id IS NOT NULL AND replied_at IS NOT NULL))
);
CREATE INDEX idx_family_concerns_status ON family_concerns(organization_id, status, id DESC);
CREATE INDEX idx_family_concerns_raiser ON family_concerns(organization_id, raised_by_user_id, id DESC);
