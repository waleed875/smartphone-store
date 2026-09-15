-- Phase 5: cash sessions, expenses, cash adjustments and accounting views.

INSERT INTO accounts(code,name,kind) VALUES
 ('3010','Owner contributions','EQUITY'),
 ('3100','Owner drawings','EQUITY'),
 ('4190','Cash overage','REVENUE'),
 ('5100','Operating expenses','EXPENSE'),
 ('5190','Cash shortage','EXPENSE')
ON CONFLICT (code) DO NOTHING;

CREATE TABLE expense_categories (
 id UUID PRIMARY KEY,
 code VARCHAR(40) NOT NULL UNIQUE,
 name VARCHAR(160) NOT NULL CHECK (btrim(name)<>''),
 account_code VARCHAR(20) NOT NULL REFERENCES accounts(code),
 active BOOLEAN NOT NULL DEFAULT true
);
INSERT INTO expense_categories(id,code,name,account_code) VALUES
 ('20000000-0000-0000-0000-000000000001','GENERAL','مصروفات تشغيلية','5100')
ON CONFLICT (code) DO NOTHING;

CREATE SEQUENCE cash_session_number_seq;
CREATE TABLE cash_sessions (
 id UUID PRIMARY KEY,
 session_number VARCHAR(40) NOT NULL UNIQUE,
 currency VARCHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
 opening_balance NUMERIC(18,4) NOT NULL CHECK (opening_balance>=0),
 status VARCHAR(20) NOT NULL CHECK (status IN ('OPEN','CLOSED')),
 opening_notes VARCHAR(1000) NOT NULL DEFAULT '',
 open_idempotency_key UUID NOT NULL UNIQUE,
 open_request_hash VARCHAR(64) NOT NULL,
 opened_by UUID NOT NULL REFERENCES app_users(id),
 opened_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 counted_balance NUMERIC(18,4),
 expected_balance NUMERIC(18,4),
 variance NUMERIC(18,4),
 closing_notes VARCHAR(1000),
 closed_by UUID REFERENCES app_users(id),
 closed_at TIMESTAMPTZ,
 CHECK ((status='OPEN' AND counted_balance IS NULL AND expected_balance IS NULL AND variance IS NULL AND closed_by IS NULL AND closed_at IS NULL) OR
        (status='CLOSED' AND counted_balance IS NOT NULL AND expected_balance IS NOT NULL AND variance=counted_balance-expected_balance AND closed_by IS NOT NULL AND closed_at IS NOT NULL))
);
CREATE UNIQUE INDEX one_open_cash_session_per_currency ON cash_sessions(currency) WHERE status='OPEN';
CREATE INDEX cash_sessions_date_idx ON cash_sessions(opened_at DESC,id);

CREATE SEQUENCE expense_number_seq;
CREATE TABLE expenses (
 id UUID PRIMARY KEY,
 expense_number VARCHAR(40) NOT NULL UNIQUE,
 category_id UUID NOT NULL REFERENCES expense_categories(id),
 payment_method_id UUID NOT NULL REFERENCES payment_methods(id),
 currency VARCHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
 amount NUMERIC(18,4) NOT NULL CHECK (amount>0),
 description VARCHAR(500) NOT NULL CHECK (btrim(description)<>''),
 reference VARCHAR(160) NOT NULL DEFAULT '',
 idempotency_key UUID NOT NULL UNIQUE,
 request_hash VARCHAR(64) NOT NULL,
 created_by UUID NOT NULL REFERENCES app_users(id),
 spent_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX expenses_date_idx ON expenses(spent_at DESC,id);

CREATE SEQUENCE cash_adjustment_number_seq;
CREATE TABLE cash_adjustments (
 id UUID PRIMARY KEY,
 adjustment_number VARCHAR(40) NOT NULL UNIQUE,
 session_id UUID NOT NULL REFERENCES cash_sessions(id),
 direction VARCHAR(10) NOT NULL CHECK (direction IN ('IN','OUT')),
 amount NUMERIC(18,4) NOT NULL CHECK (amount>0),
 reason VARCHAR(500) NOT NULL CHECK (btrim(reason)<>''),
 idempotency_key UUID NOT NULL UNIQUE,
 request_hash VARCHAR(64) NOT NULL,
 created_by UUID NOT NULL REFERENCES app_users(id),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX cash_adjustments_session_idx ON cash_adjustments(session_id,created_at,id);

ALTER TABLE journal_entries DROP CONSTRAINT journal_entries_source_type_check;
ALTER TABLE journal_entries ADD CONSTRAINT journal_entries_source_type_check
 CHECK (source_type IN ('OPENING_STOCK','PURCHASE_RECEIPT','SUPPLIER_PAYMENT','PURCHASE_RETURN','SALE','CUSTOMER_PAYMENT','SALE_RETURN','EXPENSE','CASH_ADJUSTMENT','CASH_VARIANCE'));

CREATE FUNCTION protect_cash_session() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Cash sessions cannot be deleted' USING ERRCODE='23514'; END IF;
 IF OLD.status='CLOSED' THEN RAISE EXCEPTION 'Closed cash session is immutable' USING ERRCODE='23514'; END IF;
 IF NEW.id<>OLD.id OR NEW.session_number<>OLD.session_number OR NEW.currency<>OLD.currency OR
    NEW.opening_balance<>OLD.opening_balance OR NEW.opening_notes<>OLD.opening_notes OR
    NEW.open_idempotency_key<>OLD.open_idempotency_key OR NEW.open_request_hash<>OLD.open_request_hash OR
    NEW.opened_by<>OLD.opened_by OR NEW.opened_at<>OLD.opened_at
 THEN RAISE EXCEPTION 'Cash session opening data is immutable' USING ERRCODE='23514'; END IF;
 IF NEW.status<>'CLOSED' THEN RAISE EXCEPTION 'Cash session can only transition to CLOSED' USING ERRCODE='23514'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER protect_cash_session_row BEFORE UPDATE OR DELETE ON cash_sessions FOR EACH ROW EXECUTE FUNCTION protect_cash_session();
CREATE TRIGGER immutable_expense BEFORE UPDATE OR DELETE ON expenses FOR EACH ROW EXECUTE FUNCTION deny_ledger_mutation();
CREATE TRIGGER immutable_cash_adjustment BEFORE UPDATE OR DELETE ON cash_adjustments FOR EACH ROW EXECUTE FUNCTION deny_ledger_mutation();
