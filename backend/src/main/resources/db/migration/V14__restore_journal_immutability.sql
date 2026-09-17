-- Restore append-only protection after the V13 accounting-date backfill.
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
    ALTER TABLE journal_entries ENABLE TRIGGER immutable_journal;
  END IF;
END $$;
