-- Phase 4a: customers and completed POS sales.
INSERT INTO accounts(code,name,kind) VALUES
 ('1100','Accounts receivable','ASSET'),
 ('4000','Sales revenue','REVENUE'),
 ('5000','Cost of goods sold','EXPENSE')
ON CONFLICT (code) DO NOTHING;

CREATE SEQUENCE customer_number_seq;
CREATE TABLE customers (
 id UUID PRIMARY KEY,
 code VARCHAR(40) NOT NULL UNIQUE,
 name VARCHAR(160) NOT NULL CHECK (btrim(name)<>''),
 phone VARCHAR(30) NOT NULL DEFAULT '',
 whatsapp VARCHAR(30) NOT NULL DEFAULT '',
 address VARCHAR(500) NOT NULL DEFAULT '',
 notes VARCHAR(1000) NOT NULL DEFAULT '',
 active BOOLEAN NOT NULL DEFAULT true,
 version BIGINT NOT NULL DEFAULT 0,
 idempotency_key UUID NOT NULL UNIQUE,
 request_hash VARCHAR(64) NOT NULL,
 created_by UUID NOT NULL REFERENCES app_users(id),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX customers_search_idx ON customers(lower(name),phone,code);

CREATE SEQUENCE sale_number_seq;
CREATE TABLE sales (
 id UUID PRIMARY KEY,
 document_number VARCHAR(40) NOT NULL UNIQUE,
 warehouse_id UUID NOT NULL REFERENCES warehouses(id),
 customer_id UUID REFERENCES customers(id),
 currency VARCHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
 status VARCHAR(24) NOT NULL CHECK (status IN ('COMPLETED','PARTIALLY_RETURNED','RETURNED','VOIDED')),
 subtotal NUMERIC(18,4) NOT NULL CHECK (subtotal>0),
 discount NUMERIC(18,4) NOT NULL DEFAULT 0 CHECK (discount>=0 AND discount<=subtotal),
 total NUMERIC(18,4) NOT NULL CHECK (total=subtotal-discount AND total>0),
 paid NUMERIC(18,4) NOT NULL CHECK (paid>=0 AND paid<=total),
 balance NUMERIC(18,4) NOT NULL CHECK (balance=total-paid AND balance>=0),
 notes VARCHAR(1000) NOT NULL DEFAULT '',
 idempotency_key UUID NOT NULL UNIQUE,
 request_hash VARCHAR(64) NOT NULL,
 created_by UUID NOT NULL REFERENCES app_users(id),
 completed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CHECK (balance=0 OR customer_id IS NOT NULL)
);
CREATE INDEX sales_date_idx ON sales(completed_at DESC,id);
CREATE INDEX sales_customer_idx ON sales(customer_id,completed_at DESC);

CREATE TABLE sale_items (
 id UUID PRIMARY KEY,
 sale_id UUID NOT NULL REFERENCES sales(id),
 line_number INTEGER NOT NULL CHECK (line_number BETWEEN 1 AND 100),
 variant_id UUID NOT NULL REFERENCES product_variants(id),
 description VARCHAR(350) NOT NULL,
 sku VARCHAR(80) NOT NULL,
 tracking VARCHAR(20) NOT NULL CHECK (tracking IN ('QUANTITY','SERIALIZED')),
 quantity INTEGER NOT NULL CHECK (quantity>0),
 unit_price NUMERIC(18,4) NOT NULL CHECK (unit_price>0),
 gross_total NUMERIC(18,4) NOT NULL CHECK (gross_total=quantity*unit_price),
 discount_share NUMERIC(18,4) NOT NULL CHECK (discount_share>=0 AND discount_share<gross_total),
 net_total NUMERIC(18,4) NOT NULL CHECK (net_total=gross_total-discount_share AND net_total>0),
 cost_total NUMERIC(18,4) NOT NULL CHECK (cost_total>=0),
 UNIQUE(sale_id,line_number), UNIQUE(sale_id,variant_id)
);
CREATE TABLE sale_serial_items (
 sale_item_id UUID NOT NULL REFERENCES sale_items(id),
 serial_item_id UUID NOT NULL UNIQUE REFERENCES inventory_serial_items(id),
 PRIMARY KEY(sale_item_id,serial_item_id)
);
CREATE TABLE sale_payments (
 id UUID PRIMARY KEY,
 sale_id UUID NOT NULL REFERENCES sales(id),
 payment_method_id UUID NOT NULL REFERENCES payment_methods(id),
 amount NUMERIC(18,4) NOT NULL CHECK (amount>0),
 reference VARCHAR(160) NOT NULL DEFAULT ''
);
CREATE INDEX sale_payments_sale_idx ON sale_payments(sale_id);

CREATE TABLE customer_ledger_entries (
 id UUID PRIMARY KEY,
 customer_id UUID NOT NULL REFERENCES customers(id),
 source_type VARCHAR(30) NOT NULL CHECK (source_type IN ('SALE')),
 source_id UUID NOT NULL UNIQUE REFERENCES sales(id),
 debit NUMERIC(18,4) NOT NULL DEFAULT 0,
 credit NUMERIC(18,4) NOT NULL DEFAULT 0,
 currency VARCHAR(3) NOT NULL,
 created_by UUID NOT NULL REFERENCES app_users(id),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CHECK ((debit>0 AND credit=0) OR (credit>0 AND debit=0))
);
CREATE INDEX customer_ledger_customer_idx ON customer_ledger_entries(customer_id,created_at,id);

ALTER TABLE stock_movements ADD COLUMN sale_item_id UUID REFERENCES sale_items(id);
CREATE INDEX stock_movements_sale_item_idx ON stock_movements(sale_item_id);

ALTER TABLE journal_entries DROP CONSTRAINT journal_entries_source_type_check;
ALTER TABLE journal_entries ADD CONSTRAINT journal_entries_source_type_check
 CHECK (source_type IN ('OPENING_STOCK','PURCHASE_RECEIPT','SUPPLIER_PAYMENT','PURCHASE_RETURN','SALE'));

CREATE FUNCTION deny_sale_posting_mutation() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Posted sales records are append-only' USING ERRCODE='23514'; END $$;
CREATE TRIGGER immutable_sale BEFORE UPDATE OR DELETE ON sales FOR EACH ROW EXECUTE FUNCTION deny_sale_posting_mutation();
CREATE TRIGGER immutable_sale_item BEFORE UPDATE OR DELETE ON sale_items FOR EACH ROW EXECUTE FUNCTION deny_sale_posting_mutation();
CREATE TRIGGER immutable_sale_serial BEFORE UPDATE OR DELETE ON sale_serial_items FOR EACH ROW EXECUTE FUNCTION deny_sale_posting_mutation();
CREATE TRIGGER immutable_sale_payment BEFORE UPDATE OR DELETE ON sale_payments FOR EACH ROW EXECUTE FUNCTION deny_sale_posting_mutation();
CREATE TRIGGER immutable_customer_ledger BEFORE UPDATE OR DELETE ON customer_ledger_entries FOR EACH ROW EXECUTE FUNCTION deny_sale_posting_mutation();
