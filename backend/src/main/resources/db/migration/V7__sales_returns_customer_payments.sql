-- Phase 4b: customer collections and posted sales returns.

CREATE SEQUENCE customer_payment_number_seq;
CREATE TABLE customer_payments (
 id UUID PRIMARY KEY,
 payment_number VARCHAR(40) NOT NULL UNIQUE,
 customer_id UUID NOT NULL REFERENCES customers(id),
 payment_method_id UUID NOT NULL REFERENCES payment_methods(id),
 currency VARCHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
 amount NUMERIC(18,4) NOT NULL CHECK (amount > 0),
 reference VARCHAR(160) NOT NULL DEFAULT '',
 notes VARCHAR(1000) NOT NULL DEFAULT '',
 idempotency_key UUID NOT NULL UNIQUE,
 request_hash VARCHAR(64) NOT NULL,
 created_by UUID NOT NULL REFERENCES app_users(id),
 paid_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX customer_payments_customer_idx ON customer_payments(customer_id,paid_at,id);

CREATE SEQUENCE sale_return_number_seq;
CREATE TABLE sale_returns (
 id UUID PRIMARY KEY,
 return_number VARCHAR(40) NOT NULL UNIQUE,
 sale_id UUID NOT NULL REFERENCES sales(id),
 customer_id UUID REFERENCES customers(id),
 warehouse_id UUID NOT NULL REFERENCES warehouses(id),
 currency VARCHAR(3) NOT NULL,
 refund_method_id UUID REFERENCES payment_methods(id),
 refund_to_receivable BOOLEAN NOT NULL DEFAULT false,
 total NUMERIC(18,4) NOT NULL CHECK (total > 0),
 cost_total NUMERIC(18,4) NOT NULL CHECK (cost_total >= 0),
 notes VARCHAR(1000) NOT NULL DEFAULT '',
 idempotency_key UUID NOT NULL UNIQUE,
 request_hash VARCHAR(64) NOT NULL,
 created_by UUID NOT NULL REFERENCES app_users(id),
 returned_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CHECK ((refund_to_receivable AND customer_id IS NOT NULL AND refund_method_id IS NULL) OR
        (NOT refund_to_receivable AND refund_method_id IS NOT NULL))
);
CREATE INDEX sale_returns_sale_idx ON sale_returns(sale_id,returned_at,id);

CREATE TABLE sale_return_lines (
 id UUID PRIMARY KEY,
 return_id UUID NOT NULL REFERENCES sale_returns(id),
 sale_item_id UUID NOT NULL REFERENCES sale_items(id),
 variant_id UUID NOT NULL REFERENCES product_variants(id),
 quantity INTEGER NOT NULL CHECK (quantity > 0),
 amount NUMERIC(18,4) NOT NULL CHECK (amount > 0),
 cost_amount NUMERIC(18,4) NOT NULL CHECK (cost_amount >= 0),
 UNIQUE(return_id,sale_item_id)
);
CREATE INDEX sale_return_lines_sale_item_idx ON sale_return_lines(sale_item_id);

-- A device may be sold, returned, sold again and returned again over its lifetime.
-- Historical sale/return rows therefore must not reserve serial_item_id globally.
CREATE TABLE sale_return_serial_items (
 return_line_id UUID NOT NULL REFERENCES sale_return_lines(id),
 serial_item_id UUID NOT NULL REFERENCES inventory_serial_items(id),
 PRIMARY KEY(return_line_id,serial_item_id)
);
CREATE INDEX sale_return_serial_item_idx ON sale_return_serial_items(serial_item_id);

ALTER TABLE stock_movements ADD COLUMN sale_return_line_id UUID REFERENCES sale_return_lines(id);
CREATE INDEX stock_movements_sale_return_line_idx ON stock_movements(sale_return_line_id);

-- V6 declared these constraints inline, so generated names can differ.
DO $$
DECLARE c RECORD;
BEGIN
 FOR c IN
   SELECT conname FROM pg_constraint
   WHERE conrelid='customer_ledger_entries'::regclass
     AND contype='c'
     AND pg_get_constraintdef(oid) ILIKE '%source_type%'
 LOOP
   EXECUTE format('ALTER TABLE customer_ledger_entries DROP CONSTRAINT %I',c.conname);
 END LOOP;
END $$;
ALTER TABLE customer_ledger_entries ADD CONSTRAINT customer_ledger_entries_source_type_check
 CHECK (source_type IN ('SALE','CUSTOMER_PAYMENT','SALE_RETURN'));

-- source_id becomes polymorphic in V7, so remove the V6 FK to sales plus its single-column uniqueness.
DO $$
DECLARE c RECORD;
BEGIN
 FOR c IN
   SELECT conname FROM pg_constraint
   WHERE conrelid='customer_ledger_entries'::regclass
     AND contype='f'
     AND pg_get_constraintdef(oid) ILIKE '%(source_id)%'
 LOOP
   EXECUTE format('ALTER TABLE customer_ledger_entries DROP CONSTRAINT %I',c.conname);
 END LOOP;
 FOR c IN
   SELECT conname FROM pg_constraint
   WHERE conrelid='customer_ledger_entries'::regclass
     AND contype='u'
     AND pg_get_constraintdef(oid) ILIKE '%(source_id)%'
 LOOP
   EXECUTE format('ALTER TABLE customer_ledger_entries DROP CONSTRAINT %I',c.conname);
 END LOOP;
END $$;
CREATE UNIQUE INDEX customer_ledger_source_unique ON customer_ledger_entries(source_type,source_id);

-- V6 also reserved each serialized unit forever after its first sale. Remove that historical uniqueness;
-- current availability is enforced by inventory_serial_items.status under row lock in SaleService.
DO $$
DECLARE c RECORD;
BEGIN
 FOR c IN
   SELECT conname FROM pg_constraint
   WHERE conrelid='sale_serial_items'::regclass
     AND contype='u'
     AND pg_get_constraintdef(oid) ILIKE '%(serial_item_id)%'
 LOOP
   EXECUTE format('ALTER TABLE sale_serial_items DROP CONSTRAINT %I',c.conname);
 END LOOP;
END $$;
CREATE INDEX sale_serial_items_serial_idx ON sale_serial_items(serial_item_id);

ALTER TABLE journal_entries DROP CONSTRAINT journal_entries_source_type_check;
ALTER TABLE journal_entries ADD CONSTRAINT journal_entries_source_type_check
 CHECK (source_type IN ('OPENING_STOCK','PURCHASE_RECEIPT','SUPPLIER_PAYMENT','PURCHASE_RETURN','SALE','CUSTOMER_PAYMENT','SALE_RETURN'));

-- Only the sale header trigger changes. Keep deny_sale_posting_mutation() because V6 detail/payment/ledger
-- triggers still depend on it and those posted records remain immutable.
DROP TRIGGER immutable_sale ON sales;
CREATE FUNCTION protect_sale_header() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Posted sales records are append-only' USING ERRCODE='23514'; END IF;
 IF NEW.id<>OLD.id OR NEW.document_number<>OLD.document_number OR NEW.warehouse_id<>OLD.warehouse_id OR
    NEW.customer_id IS DISTINCT FROM OLD.customer_id OR NEW.currency<>OLD.currency OR NEW.subtotal<>OLD.subtotal OR
    NEW.discount<>OLD.discount OR NEW.total<>OLD.total OR NEW.paid<>OLD.paid OR NEW.balance<>OLD.balance OR
    NEW.notes<>OLD.notes OR NEW.idempotency_key<>OLD.idempotency_key OR NEW.request_hash<>OLD.request_hash OR
    NEW.created_by<>OLD.created_by OR NEW.completed_at<>OLD.completed_at
 THEN RAISE EXCEPTION 'Posted sale economics are immutable' USING ERRCODE='23514'; END IF;
 IF NOT ((OLD.status='COMPLETED' AND NEW.status IN ('PARTIALLY_RETURNED','RETURNED')) OR
         (OLD.status='PARTIALLY_RETURNED' AND NEW.status='RETURNED') OR NEW.status=OLD.status)
 THEN RAISE EXCEPTION 'Invalid sale status transition' USING ERRCODE='23514'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER protect_sale BEFORE UPDATE OR DELETE ON sales FOR EACH ROW EXECUTE FUNCTION protect_sale_header();

CREATE FUNCTION deny_sales_aftercare_mutation() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Posted sales aftercare records are append-only' USING ERRCODE='23514'; END $$;
CREATE TRIGGER immutable_customer_payment BEFORE UPDATE OR DELETE ON customer_payments FOR EACH ROW EXECUTE FUNCTION deny_sales_aftercare_mutation();
CREATE TRIGGER immutable_sale_return BEFORE UPDATE OR DELETE ON sale_returns FOR EACH ROW EXECUTE FUNCTION deny_sales_aftercare_mutation();
CREATE TRIGGER immutable_sale_return_line BEFORE UPDATE OR DELETE ON sale_return_lines FOR EACH ROW EXECUTE FUNCTION deny_sales_aftercare_mutation();
CREATE TRIGGER immutable_sale_return_serial BEFORE UPDATE OR DELETE ON sale_return_serial_items FOR EACH ROW EXECUTE FUNCTION deny_sales_aftercare_mutation();
