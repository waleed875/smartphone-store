-- Harden purchase drafts before inventory-adjustment V16.
-- An invoice number remains reserved for a supplier while the purchase is DRAFT or RECEIVED.
DO $$
BEGIN
 IF EXISTS (
   SELECT 1
   FROM purchase_drafts
   WHERE supplier_invoice <> '' AND status <> 'CANCELLED'
   GROUP BY supplier_id, lower(btrim(supplier_invoice))
   HAVING count(*) > 1
 ) THEN
   RAISE EXCEPTION 'Duplicate active/received supplier invoice numbers exist; reconcile them before applying V15'
     USING ERRCODE='23505';
 END IF;
END $$;

DROP INDEX IF EXISTS purchase_drafts_invoice_key;
CREATE UNIQUE INDEX purchase_drafts_invoice_key
 ON purchase_drafts(supplier_id, lower(btrim(supplier_invoice)))
 WHERE supplier_invoice <> '' AND status <> 'CANCELLED';
