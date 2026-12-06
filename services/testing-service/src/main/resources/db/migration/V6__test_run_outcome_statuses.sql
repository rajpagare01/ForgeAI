-- V6: Allow explicit SKIPPED, NEUTRAL, and UNVERIFIED test run statuses instead of collapsing them to PASSED.
DO $$
DECLARE
    constraint_name TEXT;
BEGIN
    SELECT con.conname INTO constraint_name
    FROM pg_constraint con
    JOIN pg_class rel ON rel.oid = con.conrelid
    JOIN pg_attribute att ON att.attrelid = rel.oid AND att.attnum = ANY(con.conkey)
    WHERE rel.relname = 'test_runs'
      AND con.contype = 'c'
      AND att.attname = 'status';
    IF constraint_name IS NOT NULL THEN
        EXECUTE format('ALTER TABLE test_runs DROP CONSTRAINT %I', constraint_name);
    END IF;
END $$;

ALTER TABLE test_runs
    ADD CONSTRAINT chk_test_runs_status
    CHECK (status IN ('QUEUED', 'RUNNING', 'PASSED', 'FAILED', 'CANCELLED', 'SKIPPED', 'NEUTRAL', 'UNVERIFIED'));
