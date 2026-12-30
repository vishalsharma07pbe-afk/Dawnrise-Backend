CREATE TABLE fee_structures (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    name VARCHAR(120) NOT NULL CHECK (BTRIM(name) <> ''),
    description VARCHAR(500),
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','ARCHIVED')),
    version BIGINT NOT NULL DEFAULT 0,
    created_by_user_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (id, organization_id)
);
CREATE UNIQUE INDEX uk_fee_structures_active_name
    ON fee_structures(organization_id, LOWER(name)) WHERE status = 'ACTIVE';

CREATE TABLE fee_structure_items (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    structure_id BIGINT NOT NULL,
    position INTEGER NOT NULL,
    name VARCHAR(120) NOT NULL CHECK (BTRIM(name) <> ''),
    amount NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    UNIQUE (structure_id, position),
    FOREIGN KEY (structure_id, organization_id) REFERENCES fee_structures(id, organization_id)
);

CREATE TABLE fee_invoices (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    invoice_number VARCHAR(32) NOT NULL,
    structure_id BIGINT NOT NULL,
    student_user_id BIGINT NOT NULL CHECK (student_user_id > 0),
    student_name VARCHAR(255) NOT NULL,
    class_label VARCHAR(160),
    billing_period VARCHAR(60) NOT NULL CHECK (BTRIM(billing_period) <> ''),
    issued_on DATE NOT NULL,
    due_on DATE NOT NULL,
    subtotal NUMERIC(12,2) NOT NULL CHECK (subtotal > 0),
    concession NUMERIC(12,2) NOT NULL DEFAULT 0 CHECK (concession >= 0),
    concession_reason VARCHAR(500),
    total NUMERIC(12,2) GENERATED ALWAYS AS (subtotal - concession) STORED,
    paid NUMERIC(12,2) NOT NULL DEFAULT 0 CHECK (paid >= 0),
    status VARCHAR(16) NOT NULL DEFAULT 'ISSUED' CHECK (status IN ('ISSUED','CANCELLED')),
    cancellation_reason VARCHAR(500),
    version BIGINT NOT NULL DEFAULT 0,
    created_by_user_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (id, organization_id),
    UNIQUE (organization_id, invoice_number),
    FOREIGN KEY (structure_id, organization_id) REFERENCES fee_structures(id, organization_id),
    CHECK (due_on >= issued_on),
    CHECK (paid <= subtotal - concession),
    CHECK (concession = 0 OR BTRIM(COALESCE(concession_reason, '')) <> ''),
    CHECK (status <> 'CANCELLED' OR (paid = 0 AND BTRIM(COALESCE(cancellation_reason, '')) <> ''))
);
-- One live invoice per student, structure and billing period makes bulk issue safe to repeat.
CREATE UNIQUE INDEX uk_fee_invoices_live_period
    ON fee_invoices(organization_id, student_user_id, structure_id, LOWER(billing_period))
    WHERE status = 'ISSUED';
CREATE INDEX idx_fee_invoices_student ON fee_invoices(organization_id, student_user_id, due_on DESC);
CREATE INDEX idx_fee_invoices_due ON fee_invoices(organization_id, status, due_on);

CREATE TABLE fee_invoice_lines (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    invoice_id BIGINT NOT NULL,
    position INTEGER NOT NULL,
    name VARCHAR(120) NOT NULL,
    amount NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    UNIQUE (invoice_id, position),
    FOREIGN KEY (invoice_id, organization_id) REFERENCES fee_invoices(id, organization_id)
);

CREATE TABLE fee_payments (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    invoice_id BIGINT NOT NULL,
    receipt_number VARCHAR(32) NOT NULL,
    idempotency_key UUID NOT NULL,
    amount NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    method VARCHAR(20) NOT NULL CHECK (method IN ('CASH','UPI','CARD','BANK_TRANSFER','CHEQUE')),
    reference VARCHAR(120),
    paid_on DATE NOT NULL,
    received_by_user_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reversed_at TIMESTAMPTZ,
    reversed_by_user_id BIGINT,
    reversal_reason VARCHAR(500),
    UNIQUE (organization_id, receipt_number),
    UNIQUE (organization_id, idempotency_key),
    FOREIGN KEY (invoice_id, organization_id) REFERENCES fee_invoices(id, organization_id),
    CHECK (method = 'CASH' OR BTRIM(COALESCE(reference, '')) <> ''),
    CHECK ((reversed_at IS NULL AND reversed_by_user_id IS NULL AND reversal_reason IS NULL)
        OR (reversed_at IS NOT NULL AND reversed_by_user_id IS NOT NULL AND BTRIM(COALESCE(reversal_reason, '')) <> ''))
);
CREATE INDEX idx_fee_payments_invoice ON fee_payments(organization_id, invoice_id, id);
CREATE INDEX idx_fee_payments_date ON fee_payments(organization_id, paid_on);

-- A receipt never changes. The only permitted update is recording its reversal once.
CREATE FUNCTION protect_fee_payment() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN RAISE EXCEPTION 'Fee payments cannot be deleted'; END IF;
    IF OLD.reversed_at IS NOT NULL
        OR (NEW.id, NEW.organization_id, NEW.invoice_id, NEW.receipt_number, NEW.idempotency_key, NEW.amount,
            NEW.method, NEW.reference, NEW.paid_on, NEW.received_by_user_id, NEW.created_at)
           IS DISTINCT FROM
           (OLD.id, OLD.organization_id, OLD.invoice_id, OLD.receipt_number, OLD.idempotency_key, OLD.amount,
            OLD.method, OLD.reference, OLD.paid_on, OLD.received_by_user_id, OLD.created_at)
    THEN RAISE EXCEPTION 'Fee payments are immutable'; END IF;
    RETURN NEW;
END; $$;
CREATE TRIGGER trg_fee_payments_protected BEFORE UPDATE OR DELETE ON fee_payments
    FOR EACH ROW EXECUTE FUNCTION protect_fee_payment();
