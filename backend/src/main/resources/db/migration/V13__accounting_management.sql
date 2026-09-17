-- Accounting V2 management: account lifecycle, fiscal periods, and manual journals.
ALTER TABLE accounts ADD COLUMN active BOOLEAN NOT NULL DEFAULT true;
ALTER TABLE accounts ADD COLUMN system_account BOOLEAN NOT NULL DEFAULT false;
UPDATE accounts SET system_account=true WHERE code IN ('1000','1100','1200','2000','2100','3000','3010','3100','4000','4190','5000','5100','5190');

ALTER TABLE journal_entries ADD COLUMN accounting_date DATE;
UPDATE journal_entries SET accounting_date=(created_at AT TIME ZONE 'UTC')::date WHERE accounting_date IS NULL;
ALTER TABLE journal_entries ALTER COLUMN accounting_date SET DEFAULT current_date;
ALTER TABLE journal_entries ALTER COLUMN accounting_date SET NOT NULL;
CREATE INDEX journal_entries_accounting_date_idx ON journal_entries(accounting_date,id);

CREATE TABLE fiscal_periods (
 id UUID PRIMARY KEY,
 name VARCHAR(120) NOT NULL CHECK (btrim(name)<>''),
 start_date DATE NOT NULL,
 end_date DATE NOT NULL,
 status VARCHAR(12) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','CLOSED')),
 created_by UUID NOT NULL REFERENCES app_users(id),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 closed_by UUID REFERENCES app_users(id),
 closed_at TIMESTAMPTZ,
 CHECK (end_date>=start_date),
 CHECK ((status='OPEN' AND closed_by IS NULL AND closed_at IS NULL) OR (status='CLOSED' AND closed_by IS NOT NULL AND closed_at IS NOT NULL))
);
CREATE UNIQUE INDEX fiscal_periods_range_key ON fiscal_periods(start_date,end_date);
CREATE INDEX fiscal_periods_dates_idx ON fiscal_periods(start_date,end_date,status);

CREATE FUNCTION reject_closed_period_posting() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF EXISTS(SELECT 1 FROM fiscal_periods WHERE status='CLOSED' AND NEW.accounting_date BETWEEN start_date AND end_date) THEN
  RAISE EXCEPTION 'Cannot post into a closed fiscal period' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER journal_closed_period_guard BEFORE INSERT ON journal_entries FOR EACH ROW EXECUTE FUNCTION reject_closed_period_posting();

CREATE TABLE manual_journals (
 id UUID PRIMARY KEY,
 document_number VARCHAR(40) NOT NULL UNIQUE,
 entry_id UUID NOT NULL UNIQUE REFERENCES journal_entries(id),
 entry_date DATE NOT NULL,
 description VARCHAR(500) NOT NULL CHECK (btrim(description)<>''),
 idempotency_key UUID NOT NULL UNIQUE,
 request_hash VARCHAR(64) NOT NULL,
 created_by UUID NOT NULL REFERENCES app_users(id),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE SEQUENCE manual_journal_number_seq;

ALTER TABLE journal_entries DROP CONSTRAINT journal_entries_source_type_check;
ALTER TABLE journal_entries ADD CONSTRAINT journal_entries_source_type_check CHECK (source_type IN (
 'OPENING_STOCK','PURCHASE_RECEIPT','SUPPLIER_PAYMENT','PURCHASE_RETURN','SALE','CUSTOMER_PAYMENT','SALE_RETURN',
 'EXPENSE','CASH_ADJUSTMENT','CASH_VARIANCE','MANUAL_JOURNAL'
));

CREATE FUNCTION deny_period_mutation() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Fiscal periods cannot be deleted' USING ERRCODE='23514'; END IF;
 IF OLD.status='CLOSED' THEN RAISE EXCEPTION 'Closed fiscal period is immutable' USING ERRCODE='23514'; END IF;
 IF NEW.start_date<>OLD.start_date OR NEW.end_date<>OLD.end_date OR NEW.name<>OLD.name THEN
  RAISE EXCEPTION 'Fiscal period definition is immutable' USING ERRCODE='23514';
 END IF;
 IF NEW.status<>'CLOSED' THEN RAISE EXCEPTION 'Fiscal period can only transition to CLOSED' USING ERRCODE='23514'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER protect_fiscal_period BEFORE UPDATE OR DELETE ON fiscal_periods FOR EACH ROW EXECUTE FUNCTION deny_period_mutation();
CREATE TRIGGER immutable_manual_journal BEFORE UPDATE OR DELETE ON manual_journals FOR EACH ROW EXECUTE FUNCTION deny_ledger_mutation();
