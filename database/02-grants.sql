\set ON_ERROR_STOP on
BEGIN;
GRANT CONNECT ON DATABASE :"DBNAME" TO :"app_role";
GRANT USAGE ON SCHEMA public, devops_lab TO :"app_role";
GRANT SELECT ON public.alerts TO :"app_role";
GRANT SELECT, INSERT, DELETE, TRUNCATE ON devops_lab.workload TO :"app_role";
COMMIT;
