\set ON_ERROR_STOP on
BEGIN;
GRANT CONNECT ON DATABASE :"DBNAME" TO :"app_role";
GRANT USAGE ON SCHEMA public TO :"app_role";
GRANT SELECT, INSERT, TRUNCATE ON public.alerts TO :"app_role";
GRANT SELECT, INSERT, DELETE, TRUNCATE ON public.workload TO :"app_role";
-- Compatibility with existing serial-backed alert IDs.
SELECT format('GRANT USAGE ON SEQUENCE %s TO %I', seq, :'app_role')
FROM (SELECT pg_get_serial_sequence('public.alerts','id')::regclass AS seq) s
WHERE seq IS NOT NULL \gexec
COMMIT;
