-- Inventory quantity increases after opening stock has already been established.
CREATE TABLE inventory_adjustments (
 id UUID PRIMARY KEY,
 idempotency_key UUID NOT NULL UNIQUE,
 request_hash VARCHAR(64) NOT NULL,
 variant_id UUID NOT NULL REFERENCES product_variants(id),
 warehouse_id UUID NOT NULL REFERENCES warehouses(id),
 quantity INTEGER NOT NULL CHECK (quantity > 0),
 unit_cost NUMERIC(24,8) NOT NULL CHECK (unit_cost > 0),
 total_cost NUMERIC(24,4) NOT NULL CHECK (total_cost > 0),
 note VARCHAR(500) NOT NULL CHECK (btrim(note) <> ''),
 created_by UUID NOT NULL REFERENCES app_users(id),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX inventory_adjustments_stock_idx ON inventory_adjustments(variant_id,warehouse_id,created_at DESC);

INSERT INTO accounts(code,name,kind,active,system_account)
VALUES ('4195','Inventory adjustment gain','REVENUE',true,true)
ON CONFLICT (code) DO NOTHING;

ALTER TABLE journal_entries DROP CONSTRAINT journal_entries_source_type_check;
ALTER TABLE journal_entries ADD CONSTRAINT journal_entries_source_type_check CHECK (source_type IN (
 'OPENING_STOCK','PURCHASE_RECEIPT','SUPPLIER_PAYMENT','PURCHASE_RETURN','SALE','CUSTOMER_PAYMENT','SALE_RETURN',
 'EXPENSE','CASH_ADJUSTMENT','CASH_VARIANCE','MANUAL_JOURNAL','INVENTORY_ADJUSTMENT'
));

CREATE TRIGGER immutable_inventory_adjustment BEFORE UPDATE OR DELETE ON inventory_adjustments
 FOR EACH ROW EXECUTE FUNCTION deny_ledger_mutation();
