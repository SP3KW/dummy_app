\set ON_ERROR_STOP on
BEGIN;
CREATE TABLE IF NOT EXISTS public.alerts (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    message text NOT NULL
);
-- A pre-existing unmarked table must never become eligible for TRUNCATE.
CREATE SCHEMA IF NOT EXISTS devops_lab;
DO $$
BEGIN
    IF to_regclass('devops_lab.workload') IS NULL THEN
        CREATE TABLE devops_lab.workload (
            batch_id uuid NOT NULL, payload text NOT NULL, expires_at timestamptz NOT NULL
        );
        COMMENT ON TABLE devops_lab.workload IS 'DEVOPS LAB exclusive scratch v1';
    ELSIF obj_description('devops_lab.workload'::regclass,'pg_class')
          IS DISTINCT FROM 'DEVOPS LAB exclusive scratch v1' THEN
        RAISE EXCEPTION 'Existing workload table belongs to another application';
    END IF;
END $$;
CREATE INDEX IF NOT EXISTS workload_batch_expiry ON devops_lab.workload(batch_id,expires_at);
COMMIT;
