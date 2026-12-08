\set ON_ERROR_STOP on
BEGIN;
GRANT CONNECT ON DATABASE :"DBNAME" TO :"app_role";
GRANT USAGE ON SCHEMA public TO :"app_role";
GRANT SELECT ON public.alerts TO :"app_role";
GRANT SELECT, INSERT, DELETE, TRUNCATE ON public.workload TO :"app_role";
COMMIT;
