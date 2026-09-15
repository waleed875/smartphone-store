-- Phase 3c: supplier payments, statements, purchase returns and source links.

-- Link received stock back to its exact purchase receipt line for safe purchase returns.
ALTER TABLE inventory_serial_items ADD COLUMN purchase_receipt_line_id UUID REFERENCES purchase_receipt_lines(id);
CREATE INDEX inventory_serial_receipt_line_idx ON inventory_serial_items(purchase_receipt_line_id);
ALTER TABLE stock_movements ADD COLUMN purchase_receipt_line_id UUID REFERENCES purchase_receipt_lines(id);
CREATE INDEX stock_movements_receipt_line_idx ON stock_movements(purchase_receipt_line_id);

-- Supplier ledger becomes a generic append-only subledger for receipts, payments and returns.
ALTER TABLE supplier_ledger_entries DROP CONSTRAINT supplier_ledger_entries_source_id_fkey;
ALTER TABLE supplier_ledger_entries DROP CONSTRAINT supplier_ledger_entries_source_type_check;
ALTER TABLE supplier_ledger_entries ADD CONSTRAINT supplier_ledger_entries_source_type_check
 CHECK (source_type IN ('PURCHASE_RECEIPT','SUPPLIER_PAYMENT','PURCHASE_RETURN'));

INSERT INTO accounts(code,name,kind) VALUES
 ('1000','Cash','ASSET'),
 ('1010','Bank','ASSET')
ON CONFLICT (code) DO NOTHING;

CREATE TABLE payment_methods (
 id UUID PRIMARY KEY,
 code VARCHAR(40) NOT NULL UNIQUE,
 name VARCHAR(120) NOT NULL,
 account_code VARCHAR(20) NOT NULL REFERENCES accounts(code),
 active BOOLEAN NOT NULL DEFAULT true
);
INSERT INTO payment_methods(id,code,name,account_code) VALUES
 ('10000000-0000-0000-0000-000000000001','CASH','نقدي','1000'),
 ('10000000-0000-0000-0000-000000000002','BANK_TRANSFER','تحويل مصرفي','1010')
ON CONFLICT (code) DO NOTHING;

CREATE SEQUENCE supplier_payment_number_seq;
CREATE TABLE supplier_payments (
 id UUID PRIMARY KEY,
 payment_number VARCHAR(40) NOT NULL UNIQUE,
 supplier_id UUID NOT NULL REFERENCES suppliers(id),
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
CREATE INDEX supplier_payments_supplier_idx ON supplier_payments(supplier_id,paid_at,id);

CREATE SEQUENCE purchase_return_number_seq;
CREATE TABLE purchase_returns (
 id UUID PRIMARY KEY,
 return_number VARCHAR(40) NOT NULL UNIQUE,
 receipt_id UUID NOT NULL REFERENCES purchase_receipts(id),
 supplier_id UUID NOT NULL REFERENCES suppliers(id),
 warehouse_id UUID NOT NULL REFERENCES warehouses(id),
 currency VARCHAR(3) NOT NULL,
 total NUMERIC(18,4) NOT NULL CHECK (total > 0),
 notes VARCHAR(1000) NOT NULL DEFAULT '',
 idempotency_key UUID NOT NULL UNIQUE,
 request_hash VARCHAR(64) NOT NULL,
 created_by UUID NOT NULL REFERENCES app_users(id),
 returned_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX purchase_returns_receipt_idx ON purchase_returns(receipt_id,returned_at,id);
CREATE TABLE purchase_return_lines (
 id UUID PRIMARY KEY,
 return_id UUID NOT NULL REFERENCES purchase_returns(id),
 receipt_line_id UUID NOT NULL REFERENCES purchase_receipt_lines(id),
 variant_id UUID NOT NULL REFERENCES product_variants(id),
 quantity INTEGER NOT NULL CHECK (quantity > 0),
 amount NUMERIC(18,4) NOT NULL CHECK (amount > 0),
 UNIQUE(return_id,receipt_line_id)
);
CREATE INDEX purchase_return_lines_receipt_idx ON purchase_return_lines(receipt_line_id);
CREATE TABLE purchase_return_serial_items (
 return_line_id UUID NOT NULL REFERENCES purchase_return_lines(id),
 serial_item_id UUID NOT NULL UNIQUE REFERENCES inventory_serial_items(id),
 PRIMARY KEY(return_line_id,serial_item_id)
);
ALTER TABLE stock_movements ADD COLUMN purchase_return_line_id UUID REFERENCES purchase_return_lines(id);
CREATE INDEX stock_movements_return_line_idx ON stock_movements(purchase_return_line_id);

ALTER TABLE journal_entries DROP CONSTRAINT journal_entries_source_type_check;
ALTER TABLE journal_entries ADD CONSTRAINT journal_entries_source_type_check
 CHECK (source_type IN ('OPENING_STOCK','PURCHASE_RECEIPT','SUPPLIER_PAYMENT','PURCHASE_RETURN'));

CREATE TRIGGER immutable_supplier_payment BEFORE UPDATE OR DELETE ON supplier_payments
 FOR EACH ROW EXECUTE FUNCTION deny_purchase_posting_mutation();
CREATE TRIGGER immutable_purchase_return BEFORE UPDATE OR DELETE ON purchase_returns
 FOR EACH ROW EXECUTE FUNCTION deny_purchase_posting_mutation();
CREATE TRIGGER immutable_purchase_return_line BEFORE UPDATE OR DELETE ON purchase_return_lines
 FOR EACH ROW EXECUTE FUNCTION deny_purchase_posting_mutation();
CREATE TRIGGER immutable_purchase_return_serial BEFORE UPDATE OR DELETE ON purchase_return_serial_items
 FOR EACH ROW EXECUTE FUNCTION deny_purchase_posting_mutation();
