CREATE TABLE inventory_items (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL REFERENCES schools(id),
    name VARCHAR(160) NOT NULL CHECK (BTRIM(name) <> ''),
    category VARCHAR(20) NOT NULL
        CHECK (category IN ('LABORATORY','SPORTS','STATIONERY','IT','LIBRARY','FURNITURE','MAINTENANCE','OTHER')),
    location VARCHAR(120) NOT NULL,
    unit VARCHAR(24) NOT NULL DEFAULT 'pieces',
    quantity INTEGER NOT NULL DEFAULT 0 CHECK (quantity >= 0),
    damaged INTEGER NOT NULL DEFAULT 0 CHECK (damaged >= 0),
    minimum_quantity INTEGER NOT NULL DEFAULT 0 CHECK (minimum_quantity >= 0),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (id, organization_id)
);
CREATE UNIQUE INDEX uk_inventory_items_name ON inventory_items(organization_id, LOWER(name), LOWER(location));

CREATE TABLE inventory_movements (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    item_id BIGINT NOT NULL,
    kind VARCHAR(16) NOT NULL
        CHECK (kind IN ('RECEIVED','ISSUED','RETURNED','DAMAGED','REPAIRED','WRITTEN_OFF','COUNTED')),
    quantity INTEGER NOT NULL CHECK (quantity >= 0),
    quantity_after INTEGER NOT NULL CHECK (quantity_after >= 0),
    damaged_after INTEGER NOT NULL CHECK (damaged_after >= 0),
    note VARCHAR(500),
    actor_user_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (item_id, organization_id) REFERENCES inventory_items(id, organization_id)
);
CREATE INDEX idx_inventory_movements_item ON inventory_movements(organization_id, item_id, id DESC);
CREATE TRIGGER trg_inventory_movements_immutable BEFORE UPDATE OR DELETE ON inventory_movements
    FOR EACH ROW EXECUTE FUNCTION prevent_operations_history_mutation();

CREATE TABLE inventory_purchase_requests (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    item_id BIGINT NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    reason VARCHAR(500) NOT NULL CHECK (BTRIM(reason) <> ''),
    status VARCHAR(16) NOT NULL DEFAULT 'REQUESTED' CHECK (status IN ('REQUESTED','APPROVED','REJECTED','RECEIVED')),
    requested_by_user_id BIGINT NOT NULL,
    decided_by_user_id BIGINT,
    decision_note VARCHAR(500),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (item_id, organization_id) REFERENCES inventory_items(id, organization_id),
    CHECK (decided_by_user_id IS NULL OR decided_by_user_id <> requested_by_user_id),
    CHECK (status = 'REQUESTED' OR decided_by_user_id IS NOT NULL)
);
CREATE INDEX idx_inventory_purchase_requests_status ON inventory_purchase_requests(organization_id, status, id DESC);
