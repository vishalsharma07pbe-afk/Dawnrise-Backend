CREATE TABLE admission_applications (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    application_number VARCHAR(32) NOT NULL,
    applicant_name VARCHAR(255) NOT NULL CHECK (BTRIM(applicant_name) <> ''),
    date_of_birth DATE NOT NULL,
    gender VARCHAR(20) CHECK (gender IN ('FEMALE','MALE','OTHER')),
    grade_applied VARCHAR(80) NOT NULL CHECK (BTRIM(grade_applied) <> ''),
    admission_session VARCHAR(20) NOT NULL CHECK (BTRIM(admission_session) <> ''),
    guardian_name VARCHAR(255) NOT NULL CHECK (BTRIM(guardian_name) <> ''),
    guardian_phone VARCHAR(20) NOT NULL,
    guardian_email VARCHAR(255),
    previous_school VARCHAR(255),
    source VARCHAR(20) NOT NULL DEFAULT 'WALK_IN'
        CHECK (source IN ('WALK_IN','PHONE','WEBSITE','REFERRAL','EVENT','OTHER')),
    status VARCHAR(20) NOT NULL DEFAULT 'ENQUIRY'
        CHECK (status IN ('ENQUIRY','APPLIED','UNDER_REVIEW','OFFERED','CONFIRMED','REJECTED','WITHDRAWN')),
    follow_up_on DATE,
    notes VARCHAR(2000),
    student_user_id BIGINT CHECK (student_user_id > 0),
    confirmed_on DATE,
    version BIGINT NOT NULL DEFAULT 0,
    created_by_user_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (id, organization_id),
    UNIQUE (organization_id, application_number),
    CHECK ((status = 'CONFIRMED') = (confirmed_on IS NOT NULL)),
    CHECK (student_user_id IS NULL OR status = 'CONFIRMED')
);
CREATE UNIQUE INDEX uk_admission_applications_student
    ON admission_applications(organization_id, student_user_id) WHERE student_user_id IS NOT NULL;
CREATE INDEX idx_admission_applications_status ON admission_applications(organization_id, status, id DESC);
CREATE INDEX idx_admission_applications_follow_up
    ON admission_applications(organization_id, follow_up_on) WHERE follow_up_on IS NOT NULL;
