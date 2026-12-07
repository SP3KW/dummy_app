\set ON_ERROR_STOP on
-- Optional for the sample schema, run as table owner.
INSERT INTO public.alerts(message)
SELECT 'DEVOPS LAB test alert ' || i FROM generate_series(1,10) i
WHERE NOT EXISTS (SELECT 1 FROM public.alerts WHERE message='DEVOPS LAB test alert ' || i);
