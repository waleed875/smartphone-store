-- Compatibility bridge for upgrading databases that already contain posted journals.
-- V13 backfills journal_entries.accounting_date from created_at, but V2 protects
-- journal_entries with the append-only immutable_journal trigger. Disable that
-- trigger only for the migration window; V14 re-enables it immediately after V13.
DO $$
BEGIN
  IF to_regclass('public.journal_entries') IS NOT NULL
     AND EXISTS (
       SELECT 1
       FROM pg_trigger
       WHERE tgrelid = 'public.journal_entries'::regclass
         AND tgname = 'immutable_journal'
         AND NOT tgisinternal
     )
  THEN
    ALTER TABLE journal_entries DISABLE TRIGGER immutable_journal;
  END IF;
END $$;
