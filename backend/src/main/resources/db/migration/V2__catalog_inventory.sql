-- Phase 2. All quantities are individual pieces, not fractional weights.
CREATE TABLE brands (
 id UUID PRIMARY KEY, name VARCHAR(120) NOT NULL CHECK (btrim(name) <> ''),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX brands_name_key ON brands(lower(btrim(name)));
CREATE TABLE categories (
 id UUID PRIMARY KEY, name VARCHAR(120) NOT NULL CHECK (btrim(name) <> ''),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX categories_name_key ON categories(lower(btrim(name)));
CREATE TABLE warehouses (
 id UUID PRIMARY KEY, name VARCHAR(120) NOT NULL CHECK (btrim(name) <> ''),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX warehouses_name_key ON warehouses(lower(btrim(name)));
CREATE TABLE products (
 id UUID PRIMARY KEY, name VARCHAR(160) NOT NULL CHECK (btrim(name) <> ''),
 brand_id UUID REFERENCES brands(id), category_id UUID REFERENCES categories(id),
 tracking VARCHAR(20) NOT NULL CHECK (tracking IN ('SERIALIZED','QUANTITY')),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE product_variants (
 id UUID PRIMARY KEY, product_id UUID NOT NULL REFERENCES products(id),
 name VARCHAR(160) NOT NULL CHECK (btrim(name) <> ''),
 sku VARCHAR(80) NOT NULL UNIQUE CHECK (sku = upper(btrim(sku)) AND sku <> ''),
 sale_price NUMERIC(18,4) NOT NULL CHECK (sale_price >= 0),
 minimum_price NUMERIC(18,4) NOT NULL DEFAULT 0 CHECK (minimum_price >= 0 AND minimum_price <= sale_price),
 reorder_level INTEGER NOT NULL DEFAULT 0 CHECK (reorder_level >= 0),
 active BOOLEAN NOT NULL DEFAULT true, version BIGINT NOT NULL DEFAULT 0,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX variants_product_idx ON product_variants(product_id);
CREATE TABLE product_barcodes (
 id UUID PRIMARY KEY, variant_id UUID NOT NULL REFERENCES product_variants(id),
 value VARCHAR(160) NOT NULL UNIQUE CHECK (btrim(value) <> '' AND value = btrim(value))
);
CREATE INDEX barcodes_variant_idx ON product_barcodes(variant_id);
CREATE TABLE stock_balances (
 variant_id UUID NOT NULL REFERENCES product_variants(id),
 warehouse_id UUID NOT NULL REFERENCES warehouses(id),
 quantity INTEGER NOT NULL DEFAULT 0 CHECK (quantity >= 0),
 average_cost NUMERIC(18,4) NOT NULL DEFAULT 0 CHECK (average_cost >= 0),
 version BIGINT NOT NULL DEFAULT 0,
 PRIMARY KEY (variant_id, warehouse_id)
);
CREATE TABLE inventory_serial_items (
 id UUID PRIMARY KEY, variant_id UUID NOT NULL REFERENCES product_variants(id),
 warehouse_id UUID NOT NULL REFERENCES warehouses(id),
 actual_cost NUMERIC(18,4) NOT NULL CHECK (actual_cost > 0),
 status VARCHAR(40) NOT NULL CHECK (status IN ('AVAILABLE','RESERVED','SOLD','RETURNED_PENDING_INSPECTION','DAMAGED','IN_REPAIR','RETURNED_TO_SUPPLIER','LOST')),
 received_at TIMESTAMPTZ NOT NULL DEFAULT now(), version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX serial_variant_status_idx ON inventory_serial_items(variant_id, status);
CREATE TABLE serial_identifiers (
 id UUID PRIMARY KEY, serial_item_id UUID NOT NULL REFERENCES inventory_serial_items(id),
 kind VARCHAR(10) NOT NULL CHECK (kind IN ('IMEI','SERIAL')),
 slot SMALLINT NOT NULL,
 value VARCHAR(160) NOT NULL CHECK (btrim(value) <> ''),
 CHECK ((kind = 'IMEI' AND slot IN (1,2) AND value ~ '^[0-9]{15}$') OR
        (kind = 'SERIAL' AND slot = 1 AND value = upper(btrim(value)))),
 UNIQUE (serial_item_id, kind, slot),
 -- One namespace for BOTH IMEI slots: IMEI1 can never equal another IMEI2.
 UNIQUE (kind, value)
);
CREATE TABLE opening_batches (
 id UUID PRIMARY KEY, idempotency_key UUID NOT NULL UNIQUE,
 request_hash VARCHAR(64) NOT NULL, variant_id UUID NOT NULL REFERENCES product_variants(id),
 warehouse_id UUID NOT NULL REFERENCES warehouses(id),
 quantity INTEGER NOT NULL CHECK (quantity > 0), total_cost NUMERIC(18,4) NOT NULL CHECK(total_cost > 0),
 note VARCHAR(500) NOT NULL CHECK (btrim(note) <> ''),
 created_by UUID NOT NULL REFERENCES app_users(id),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 -- Opening balance is a one-time setup, NOT a replacement for purchase receipts.
 UNIQUE (variant_id, warehouse_id)
);
CREATE TABLE stock_movements (
 id UUID PRIMARY KEY, variant_id UUID NOT NULL REFERENCES product_variants(id),
 warehouse_id UUID NOT NULL REFERENCES warehouses(id),
 serial_item_id UUID REFERENCES inventory_serial_items(id),
 opening_batch_id UUID REFERENCES opening_batches(id),
 movement_type VARCHAR(40) NOT NULL CHECK (movement_type IN ('OPENING','PURCHASE','SALE','SALE_RETURN','PURCHASE_RETURN','ADJUSTMENT_IN','ADJUSTMENT_OUT','TRANSFER_IN','TRANSFER_OUT','DAMAGE','LOSS')),
 quantity_delta INTEGER NOT NULL CHECK (quantity_delta <> 0),
 unit_cost NUMERIC(18,4) NOT NULL CHECK (unit_cost >= 0),
 created_by UUID NOT NULL REFERENCES app_users(id), created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CHECK (serial_item_id IS NULL OR abs(quantity_delta) = 1)
);
CREATE INDEX movements_stock_idx ON stock_movements(variant_id, warehouse_id, created_at DESC);
-- Small accounting nucleus for opening inventory only; no sales/expense reports yet.
CREATE TABLE accounts (
 code VARCHAR(20) PRIMARY KEY, name VARCHAR(160) NOT NULL,
 kind VARCHAR(20) NOT NULL CHECK (kind IN ('ASSET','LIABILITY','EQUITY','REVENUE','EXPENSE'))
);
INSERT INTO accounts(code,name,kind) VALUES
 ('1200','Inventory','ASSET'), ('3000','Opening equity','EQUITY');
CREATE TABLE journal_entries (
 id UUID PRIMARY KEY, source_type VARCHAR(40) NOT NULL CHECK (source_type = 'OPENING_STOCK'),
 source_id UUID NOT NULL UNIQUE REFERENCES opening_batches(id),
 created_by UUID NOT NULL REFERENCES app_users(id), created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE journal_entry_lines (
 id UUID PRIMARY KEY, entry_id UUID NOT NULL REFERENCES journal_entries(id),
 account_code VARCHAR(20) NOT NULL REFERENCES accounts(code),
 debit NUMERIC(18,4) NOT NULL DEFAULT 0, credit NUMERIC(18,4) NOT NULL DEFAULT 0,
 CHECK ((debit > 0 AND credit = 0) OR (credit > 0 AND debit = 0))
);
CREATE INDEX journal_lines_entry_idx ON journal_entry_lines(entry_id);
CREATE FUNCTION assert_balanced_journal() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE eid UUID; n BIGINT; dr NUMERIC; cr NUMERIC;
BEGIN
 IF TG_TABLE_NAME = 'journal_entries' THEN eid := NEW.id; ELSE eid := NEW.entry_id; END IF;
 SELECT count(*),coalesce(sum(debit),0),coalesce(sum(credit),0) INTO n,dr,cr FROM journal_entry_lines WHERE entry_id=eid;
 IF n < 2 OR dr <> cr THEN RAISE EXCEPTION 'Unbalanced journal' USING ERRCODE='23514'; END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER journal_header_balance AFTER INSERT ON journal_entries
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION assert_balanced_journal();
CREATE CONSTRAINT TRIGGER journal_lines_balance AFTER INSERT ON journal_entry_lines
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION assert_balanced_journal();
CREATE FUNCTION deny_ledger_mutation() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Append-only ledger; post a reversal instead' USING ERRCODE='23514'; END $$;
CREATE TRIGGER immutable_stock BEFORE UPDATE OR DELETE ON stock_movements
 FOR EACH ROW EXECUTE FUNCTION deny_ledger_mutation();
CREATE TRIGGER immutable_opening BEFORE UPDATE OR DELETE ON opening_batches
 FOR EACH ROW EXECUTE FUNCTION deny_ledger_mutation();
CREATE TRIGGER immutable_journal BEFORE UPDATE OR DELETE ON journal_entries
 FOR EACH ROW EXECUTE FUNCTION deny_ledger_mutation();
CREATE TRIGGER immutable_journal_lines BEFORE UPDATE OR DELETE ON journal_entry_lines
 FOR EACH ROW EXECUTE FUNCTION deny_ledger_mutation();
CREATE FUNCTION require_serial_identifier() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM serial_identifiers WHERE serial_item_id=NEW.id) THEN
  RAISE EXCEPTION 'Serial item requires an identifier' USING ERRCODE='23514';
 END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER serial_identifier_required AFTER INSERT ON inventory_serial_items
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION require_serial_identifier();
