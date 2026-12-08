\set ON_ERROR_STOP on
BEGIN;
CREATE TABLE IF NOT EXISTS public.alerts (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    message text NOT NULL
);
-- A pre-existing unmarked table must never become eligible for TRUNCATE.

DO $$
BEGIN
    IF obj_description(to_regclass('devops_lab.workload'), 'pg_class') = 'DEVOPS LAB exclusive scratch v1' THEN
        IF to_regclass('public.workload') IS NOT NULL THEN
            RAISE EXCEPTION 'Both workload tables exist; inspect them before migration';
        END IF;
        ALTER TABLE devops_lab.workload SET SCHEMA public;
    END IF;
    IF to_regclass('public.workload') IS NULL THEN
        CREATE TABLE public.workload (
            batch_id uuid NOT NULL, payload text NOT NULL, expires_at timestamptz NOT NULL
        );
        COMMENT ON TABLE public.workload IS 'DEVOPS LAB exclusive scratch v1';
    ELSIF obj_description('public.workload'::regclass,'pg_class')
          IS DISTINCT FROM 'DEVOPS LAB exclusive scratch v1' THEN
        RAISE EXCEPTION 'Existing workload table belongs to another application';
    END IF;
END $$;
ALTER TABLE public.workload ADD COLUMN IF NOT EXISTS id bigint GENERATED ALWAYS AS IDENTITY;
CREATE UNIQUE INDEX IF NOT EXISTS workload_record_id ON public.workload(id);
CREATE INDEX IF NOT EXISTS workload_batch_expiry ON public.workload(batch_id,expires_at);
COMMIT;
