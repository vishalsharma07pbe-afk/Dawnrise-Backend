CREATE TABLE payroll_salaries (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    staff_user_id BIGINT NOT NULL CHECK (staff_user_id > 0),
    staff_name VARCHAR(255) NOT NULL,
    designation VARCHAR(120),
    effective_from DATE NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','ENDED')),
    version BIGINT NOT NULL DEFAULT 0,
    created_by_user_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (id, organization_id)
);
CREATE UNIQUE INDEX uk_payroll_salaries_active
    ON payroll_salaries(organization_id, staff_user_id) WHERE status = 'ACTIVE';

CREATE TABLE payroll_salary_components (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    salary_id BIGINT NOT NULL,
    position INTEGER NOT NULL,
    kind VARCHAR(12) NOT NULL CHECK (kind IN ('EARNING','DEDUCTION')),
    name VARCHAR(120) NOT NULL CHECK (BTRIM(name) <> ''),
    amount NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    UNIQUE (salary_id, position),
    FOREIGN KEY (salary_id, organization_id) REFERENCES payroll_salaries(id, organization_id)
);

CREATE TABLE payroll_runs (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    period_month DATE NOT NULL CHECK (EXTRACT(DAY FROM period_month) = 1),
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','SUBMITTED','APPROVED','PAID','CANCELLED')),
    prepared_by_user_id BIGINT NOT NULL,
    approved_by_user_id BIGINT,
    approved_at TIMESTAMPTZ,
    paid_on DATE,
    payment_reference VARCHAR(120),
    return_reason VARCHAR(500),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (id, organization_id),
    CHECK (approved_by_user_id IS NULL OR approved_by_user_id <> prepared_by_user_id),
    CHECK (status NOT IN ('APPROVED','PAID') OR approved_by_user_id IS NOT NULL),
    CHECK ((status = 'PAID') = (paid_on IS NOT NULL))
);
CREATE UNIQUE INDEX uk_payroll_runs_live_month
    ON payroll_runs(organization_id, period_month) WHERE status <> 'CANCELLED';

CREATE TABLE payroll_payslips (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    run_id BIGINT NOT NULL,
    staff_user_id BIGINT NOT NULL CHECK (staff_user_id > 0),
    staff_name VARCHAR(255) NOT NULL,
    designation VARCHAR(120),
    unpaid_days NUMERIC(4,1) NOT NULL DEFAULT 0 CHECK (unpaid_days >= 0),
    gross NUMERIC(12,2) NOT NULL CHECK (gross >= 0),
    deductions NUMERIC(12,2) NOT NULL CHECK (deductions >= 0),
    net NUMERIC(12,2) GENERATED ALWAYS AS (gross - deductions) STORED,
    note VARCHAR(500),
    UNIQUE (id, organization_id),
    UNIQUE (run_id, staff_user_id),
    FOREIGN KEY (run_id, organization_id) REFERENCES payroll_runs(id, organization_id),
    CHECK (gross >= deductions)
);
CREATE INDEX idx_payroll_payslips_staff ON payroll_payslips(organization_id, staff_user_id, id DESC);

CREATE TABLE payroll_payslip_lines (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    payslip_id BIGINT NOT NULL,
    position INTEGER NOT NULL,
    kind VARCHAR(12) NOT NULL CHECK (kind IN ('EARNING','DEDUCTION')),
    source VARCHAR(16) NOT NULL DEFAULT 'SALARY' CHECK (source IN ('SALARY','UNPAID_DAYS','ADJUSTMENT')),
    name VARCHAR(120) NOT NULL,
    amount NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    UNIQUE (payslip_id, position),
    FOREIGN KEY (payslip_id, organization_id) REFERENCES payroll_payslips(id, organization_id)
);
