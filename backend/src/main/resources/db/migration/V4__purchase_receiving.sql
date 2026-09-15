-- Phase 3b: receive a purchase draft into stock, supplier payable and accounting atomically.
ALTER TABLE purchase_drafts DROP CONSTRAINT purchase_drafts_status_check;
ALTER TABLE purchase_drafts DROP CONSTRAINT purchase_drafts_check1;
ALTER TABLE purchase_drafts ADD CONSTRAINT purchase_drafts_status_check CHECK (status IN ('DRAFT','CANCELLED','RECEIVED'));
ALTER TABLE purchase_drafts ADD CONSTRAINT purchase_drafts_state_check CHECK (
 (status='DRAFT' AND cancel_reason IS NULL) OR
 (status='CANCELLED' AND cancel_reason IS NOT NULL AND btrim(cancel_reason)<>'') OR
 (status='RECEIVED' AND cancel_reason IS NULL));

-- Keep the exact aggregate inventory value; average_cost remains a convenient operational projection.
ALTER TABLE stock_balances ADD COLUMN total_cost NUMERIC(24,4) NOT NULL DEFAULT 0 CHECK (total_cost >= 0);
UPDATE stock_balances SET total_cost=quantity*average_cost;
ALTER TABLE stock_balances ALTER COLUMN average_cost TYPE NUMERIC(24,8);
ALTER TABLE stock_movements ALTER COLUMN unit_cost TYPE NUMERIC(24,8);
ALTER TABLE inventory_serial_items ALTER COLUMN actual_cost TYPE NUMERIC(24,8);

CREATE SEQUENCE purchase_receipt_number_seq;
CREATE TABLE purchase_receipts (
 id UUID PRIMARY KEY,
 receipt_number VARCHAR(40) NOT NULL UNIQUE,
 draft_id UUID NOT NULL UNIQUE REFERENCES purchase_drafts(id),
 supplier_id UUID NOT NULL REFERENCES suppliers(id),
 warehouse_id UUID NOT NULL REFERENCES warehouses(id),
 currency VARCHAR(3) NOT NULL,
 total NUMERIC(18,4) NOT NULL CHECK (total > 0),
 idempotency_key UUID NOT NULL UNIQUE,
 request_hash VARCHAR(64) NOT NULL,
 created_by UUID NOT NULL REFERENCES app_users(id),
 received_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE purchase_receipt_lines (
 id UUID PRIMARY KEY,
 receipt_id UUID NOT NULL REFERENCES purchase_receipts(id),
 draft_line_id UUID NOT NULL UNIQUE REFERENCES purchase_draft_lines(id),
 variant_id UUID NOT NULL REFERENCES product_variants(id),
 quantity INTEGER NOT NULL CHECK (quantity > 0),
 gross_total NUMERIC(18,4) NOT NULL CHECK (gross_total > 0),
 discount_share NUMERIC(18,4) NOT NULL CHECK (discount_share >= 0),
 net_total NUMERIC(18,4) NOT NULL CHECK (net_total > 0),
 CHECK (gross_total-discount_share=net_total),
 UNIQUE(receipt_id,variant_id)
);
CREATE TABLE supplier_ledger_entries (
 id UUID PRIMARY KEY,
 supplier_id UUID NOT NULL REFERENCES suppliers(id),
 source_type VARCHAR(30) NOT NULL CHECK (source_type IN ('PURCHASE_RECEIPT')),
 source_id UUID NOT NULL UNIQUE REFERENCES purchase_receipts(id),
 debit NUMERIC(18,4) NOT NULL DEFAULT 0,
 credit NUMERIC(18,4) NOT NULL DEFAULT 0,
 currency VARCHAR(3) NOT NULL,
 created_by UUID NOT NULL REFERENCES app_users(id),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CHECK ((debit>0 AND credit=0) OR (credit>0 AND debit=0))
);
CREATE INDEX supplier_ledger_supplier_idx ON supplier_ledger_entries(supplier_id,created_at,id);

INSERT INTO accounts(code,name,kind) VALUES ('2000','Accounts payable','LIABILITY') ON CONFLICT (code) DO NOTHING;
ALTER TABLE journal_entries DROP CONSTRAINT journal_entries_source_type_check;
ALTER TABLE journal_entries DROP CONSTRAINT journal_entries_source_id_fkey;
ALTER TABLE journal_entries ADD CONSTRAINT journal_entries_source_type_check CHECK (source_type IN ('OPENING_STOCK','PURCHASE_RECEIPT'));

CREATE OR REPLACE FUNCTION protect_purchase_draft() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Cancel a purchase draft instead of deleting it' USING ERRCODE='23514'; END IF;
 IF OLD.status<>'DRAFT' THEN RAISE EXCEPTION 'A completed purchase draft is immutable' USING ERRCODE='23514'; END IF;
 RETURN NEW;
END $$;

CREATE FUNCTION deny_purchase_posting_mutation() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Posted purchase records are append-only' USING ERRCODE='23514'; END $$;
CREATE TRIGGER immutable_purchase_receipt BEFORE UPDATE OR DELETE ON purchase_receipts FOR EACH ROW EXECUTE FUNCTION deny_purchase_posting_mutation();
CREATE TRIGGER immutable_purchase_receipt_line BEFORE UPDATE OR DELETE ON purchase_receipt_lines FOR EACH ROW EXECUTE FUNCTION deny_purchase_posting_mutation();
CREATE TRIGGER immutable_supplier_ledger BEFORE UPDATE OR DELETE ON supplier_ledger_entries FOR EACH ROW EXECUTE FUNCTION deny_purchase_posting_mutation();
