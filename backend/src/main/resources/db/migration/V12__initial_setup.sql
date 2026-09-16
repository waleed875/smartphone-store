-- Phase 20: first-run setup state.
-- Existing installations already contain users when this migration runs, so they are
-- considered configured. On a brand-new database FoundationDataInitializer creates
-- the first OWNER only after Flyway, leaving setup incomplete until the wizard runs.
ALTER TABLE store_settings
  ADD COLUMN initial_setup_completed_at TIMESTAMPTZ,
  ADD COLUMN initial_setup_completed_by UUID REFERENCES app_users(id) ON DELETE SET NULL;

UPDATE store_settings
SET initial_setup_completed_at = now()
WHERE id = 1
  AND EXISTS (SELECT 1 FROM app_users);
