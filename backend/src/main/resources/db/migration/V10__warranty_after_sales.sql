-- Phase 11: warranty entitlement snapshots and after-sales service cases.
-- Existing variants intentionally start with no configured warranty; historical sales are not backfilled with invented coverage.
ALTER TABLE product_variants
    ADD COLUMN warranty_days INTEGER NOT NULL DEFAULT 0 CHECK (warranty_days BETWEEN 0 AND 3650);

ALTER TABLE sale_items
    ADD COLUMN warranty_until DATE;

CREATE SEQUENCE warranty_case_number_seq;
CREATE TABLE warranty_cases (
    id UUID PRIMARY KEY,
    case_number VARCHAR(40) NOT NULL UNIQUE,
    case_type VARCHAR(16) NOT NULL CHECK (case_type IN ('WARRANTY','SERVICE')),
    sale_id UUID NOT NULL REFERENCES sales(id),
    sale_item_id UUID NOT NULL REFERENCES sale_items(id),
    serial_item_id UUID REFERENCES inventory_serial_items(id),
    customer_id UUID REFERENCES customers(id),
    contact_name VARCHAR(160) NOT NULL DEFAULT '',
    contact_phone VARCHAR(30) NOT NULL DEFAULT '',
    quantity INTEGER NOT NULL CHECK (quantity BETWEEN 1 AND 1000000),
    coverage_until DATE,
    status VARCHAR(24) NOT NULL CHECK (status IN ('OPEN','DIAGNOSING','WAITING_PARTS','READY','CLOSED','REJECTED')),
    issue VARCHAR(2000) NOT NULL CHECK (btrim(issue)<>''),
    received_condition VARCHAR(1000) NOT NULL DEFAULT '',
    diagnosis VARCHAR(2000) NOT NULL DEFAULT '',
    resolution VARCHAR(2000) NOT NULL DEFAULT '',
    assigned_to UUID REFERENCES app_users(id),
    idempotency_key UUID NOT NULL UNIQUE,
    request_hash VARCHAR(64) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    opened_by UUID NOT NULL REFERENCES app_users(id),
    opened_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    closed_at TIMESTAMPTZ,
    CHECK (case_type <> 'WARRANTY' OR coverage_until IS NOT NULL),
    CHECK ((status IN ('CLOSED','REJECTED')) = (closed_at IS NOT NULL))
);
CREATE INDEX warranty_cases_status_idx ON warranty_cases(status,opened_at DESC,id);
CREATE INDEX warranty_cases_sale_idx ON warranty_cases(sale_id,sale_item_id,opened_at DESC);
CREATE INDEX warranty_cases_customer_idx ON warranty_cases(customer_id,opened_at DESC) WHERE customer_id IS NOT NULL;
CREATE INDEX warranty_cases_serial_idx ON warranty_cases(serial_item_id,opened_at DESC) WHERE serial_item_id IS NOT NULL;
CREATE UNIQUE INDEX warranty_one_active_serial_case
    ON warranty_cases(serial_item_id)
    WHERE serial_item_id IS NOT NULL AND status NOT IN ('CLOSED','REJECTED');

CREATE TABLE warranty_case_events (
    id UUID PRIMARY KEY,
    case_id UUID NOT NULL REFERENCES warranty_cases(id),
    event_type VARCHAR(20) NOT NULL CHECK (event_type IN ('OPENED','TRANSITION','NOTE')),
    from_status VARCHAR(24),
    to_status VARCHAR(24) NOT NULL,
    note VARCHAR(2000) NOT NULL DEFAULT '',
    created_by UUID NOT NULL REFERENCES app_users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX warranty_case_events_case_idx ON warranty_case_events(case_id,created_at,id);

CREATE FUNCTION protect_warranty_case_source() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' THEN
        RAISE EXCEPTION 'Warranty cases are retained for audit' USING ERRCODE='23514';
    END IF;
    IF NEW.id<>OLD.id OR NEW.case_number<>OLD.case_number OR NEW.case_type<>OLD.case_type OR
       NEW.sale_id<>OLD.sale_id OR NEW.sale_item_id<>OLD.sale_item_id OR
       NEW.serial_item_id IS DISTINCT FROM OLD.serial_item_id OR NEW.customer_id IS DISTINCT FROM OLD.customer_id OR
       NEW.quantity<>OLD.quantity OR NEW.coverage_until IS DISTINCT FROM OLD.coverage_until OR
       NEW.idempotency_key<>OLD.idempotency_key OR NEW.request_hash<>OLD.request_hash OR
       NEW.opened_by<>OLD.opened_by OR NEW.opened_at<>OLD.opened_at
    THEN
        RAISE EXCEPTION 'Warranty case source data is immutable' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER protect_warranty_case BEFORE UPDATE OR DELETE ON warranty_cases
    FOR EACH ROW EXECUTE FUNCTION protect_warranty_case_source();

CREATE FUNCTION deny_warranty_event_mutation() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Warranty history is append-only' USING ERRCODE='23514'; END $$;
CREATE TRIGGER immutable_warranty_event BEFORE UPDATE OR DELETE ON warranty_case_events
    FOR EACH ROW EXECUTE FUNCTION deny_warranty_event_mutation();
