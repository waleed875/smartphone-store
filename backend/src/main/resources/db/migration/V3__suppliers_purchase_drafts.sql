-- Phase 3a: purchase DRAFTS only; V1 and V2 are unchanged.
CREATE SEQUENCE supplier_number_seq;
CREATE TABLE suppliers (
 id UUID PRIMARY KEY, code VARCHAR(40) NOT NULL UNIQUE,
 name VARCHAR(160) NOT NULL CHECK (btrim(name) <> ''),
 contact_name VARCHAR(160) NOT NULL DEFAULT '', phone VARCHAR(30) NOT NULL DEFAULT '',
 email VARCHAR(200) NOT NULL DEFAULT '', address VARCHAR(500) NOT NULL DEFAULT '', notes VARCHAR(1000) NOT NULL DEFAULT '',
 active BOOLEAN NOT NULL DEFAULT true, version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0),
 idempotency_key UUID NOT NULL UNIQUE, request_hash VARCHAR(64) NOT NULL,
 created_by UUID NOT NULL REFERENCES app_users(id),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX suppliers_name_idx ON suppliers(lower(name), id);
CREATE SEQUENCE purchase_draft_number_seq;
CREATE TABLE purchase_drafts (
 id UUID PRIMARY KEY, document_number VARCHAR(40) NOT NULL UNIQUE,
 supplier_id UUID NOT NULL REFERENCES suppliers(id), supplier_invoice VARCHAR(80) NOT NULL DEFAULT '',
 warehouse_id UUID NOT NULL REFERENCES warehouses(id), document_date DATE NOT NULL,
 currency VARCHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
 status VARCHAR(12) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','CANCELLED')),
 subtotal NUMERIC(18,4) NOT NULL CHECK (subtotal > 0), discount NUMERIC(18,4) NOT NULL DEFAULT 0 CHECK (discount >= 0),
 total NUMERIC(18,4) NOT NULL CHECK (total >= 0), notes VARCHAR(1000) NOT NULL DEFAULT '', cancel_reason VARCHAR(500),
 version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0),
 idempotency_key UUID NOT NULL UNIQUE, request_hash VARCHAR(64) NOT NULL,
 created_by UUID NOT NULL REFERENCES app_users(id),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CHECK (discount <= subtotal AND total = subtotal - discount),
 CHECK ((status = 'DRAFT' AND cancel_reason IS NULL) OR
        (status = 'CANCELLED' AND cancel_reason IS NOT NULL AND btrim(cancel_reason) <> ''))
);
CREATE UNIQUE INDEX purchase_drafts_invoice_key ON purchase_drafts(supplier_id, lower(btrim(supplier_invoice)))
 WHERE supplier_invoice <> '' AND status = 'DRAFT';
CREATE INDEX purchase_drafts_created_idx ON purchase_drafts(created_at DESC, id);
CREATE INDEX purchase_drafts_supplier_idx ON purchase_drafts(supplier_id);
CREATE TABLE purchase_draft_lines (
 id UUID PRIMARY KEY, draft_id UUID NOT NULL REFERENCES purchase_drafts(id),
 line_number INTEGER NOT NULL CHECK (line_number BETWEEN 1 AND 100),
 variant_id UUID NOT NULL REFERENCES product_variants(id), description VARCHAR(350) NOT NULL,
 sku VARCHAR(80) NOT NULL, tracking VARCHAR(20) NOT NULL CHECK (tracking IN ('QUANTITY','SERIALIZED')),
 quantity INTEGER NOT NULL CHECK (quantity BETWEEN 1 AND 1000000),
 unit_cost NUMERIC(18,4) NOT NULL CHECK (unit_cost > 0),
 line_total NUMERIC(18,4) GENERATED ALWAYS AS (quantity * unit_cost) STORED,
 UNIQUE(draft_id, line_number), UNIQUE(draft_id, variant_id)
);
CREATE FUNCTION protect_cancelled_purchase_draft() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP = 'DELETE' THEN
  RAISE EXCEPTION 'Cancel a purchase draft instead of deleting it' USING ERRCODE = '23514';
 END IF;
 IF OLD.status = 'CANCELLED' THEN
  RAISE EXCEPTION 'A cancelled draft is immutable' USING ERRCODE = '23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER protect_purchase_draft BEFORE UPDATE OR DELETE ON purchase_drafts
 FOR EACH ROW EXECUTE FUNCTION protect_cancelled_purchase_draft();
CREATE FUNCTION protect_purchase_draft_line() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE did UUID; state VARCHAR;
BEGIN
 IF TG_OP = 'DELETE' THEN did := OLD.draft_id; ELSE did := NEW.draft_id; END IF;
 IF TG_OP = 'UPDATE' AND OLD.draft_id <> NEW.draft_id THEN
  RAISE EXCEPTION 'A draft line cannot be moved' USING ERRCODE = '23514';
 END IF;
 SELECT status INTO state FROM purchase_drafts WHERE id = did FOR UPDATE;
 IF state <> 'DRAFT' THEN
  RAISE EXCEPTION 'A cancelled draft is immutable' USING ERRCODE = '23514';
 END IF;
 IF TG_OP = 'DELETE' THEN RETURN OLD; ELSE RETURN NEW; END IF;
END $$;
CREATE TRIGGER protect_draft_lines BEFORE INSERT OR UPDATE OR DELETE ON purchase_draft_lines
 FOR EACH ROW EXECUTE FUNCTION protect_purchase_draft_line();
CREATE FUNCTION assert_purchase_draft_total() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE did UUID; expected NUMERIC; actual NUMERIC; n BIGINT;
BEGIN
 IF TG_TABLE_NAME = 'purchase_drafts' THEN did := NEW.id;
 ELSIF TG_OP = 'DELETE' THEN did := OLD.draft_id;
 ELSE did := NEW.draft_id; END IF;
 SELECT subtotal INTO expected FROM purchase_drafts WHERE id = did;
 SELECT coalesce(sum(line_total),0), count(*) INTO actual,n FROM purchase_draft_lines WHERE draft_id = did;
 IF expected IS NOT NULL AND (actual <> expected OR n NOT BETWEEN 1 AND 100) THEN
  RAISE EXCEPTION 'Invalid purchase draft totals' USING ERRCODE = '23514';
 END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER purchase_draft_header_total AFTER INSERT OR UPDATE ON purchase_drafts
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION assert_purchase_draft_total();
CREATE CONSTRAINT TRIGGER purchase_draft_line_total AFTER INSERT OR UPDATE OR DELETE ON purchase_draft_lines
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION assert_purchase_draft_total();
