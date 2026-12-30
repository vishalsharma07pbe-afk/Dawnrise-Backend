-- Shared support for the school operations modules (fees, admissions, payroll,
-- transport, hostel, library and inventory).

-- Gap-tolerant, tenant-scoped numbering for invoices, receipts and applications.
CREATE TABLE operations_document_counters (
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    document_type VARCHAR(24) NOT NULL,
    document_year INTEGER NOT NULL,
    last_value BIGINT NOT NULL CHECK (last_value > 0),
    PRIMARY KEY (organization_id, document_type, document_year)
);

CREATE TABLE operations_audit (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    module VARCHAR(24) NOT NULL,
    entity_type VARCHAR(40) NOT NULL,
    entity_id BIGINT NOT NULL,
    action VARCHAR(40) NOT NULL,
    actor_user_id BIGINT NOT NULL CHECK (actor_user_id > 0),
    detail VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_operations_audit_entity
    ON operations_audit(organization_id, module, entity_type, entity_id, id DESC);

CREATE FUNCTION prevent_operations_history_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Operations history records are immutable'; END; $$;

CREATE TRIGGER trg_operations_audit_immutable
    BEFORE UPDATE OR DELETE ON operations_audit
    FOR EACH ROW EXECUTE FUNCTION prevent_operations_history_mutation();
