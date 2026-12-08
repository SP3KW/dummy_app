-- Complete DEVOPS LAB schema. Called by install.psql in a new database.
CREATE TABLE public.alerts (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    message text NOT NULL
);
CREATE TABLE public.workload (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    batch_id uuid NOT NULL,
    payload text NOT NULL,
    expires_at timestamptz NOT NULL
);
COMMENT ON TABLE public.workload IS 'DEVOPS LAB exclusive scratch v1';
CREATE INDEX workload_batch_expiry ON public.workload(batch_id, expires_at);
