GRANT CONNECT ON DATABASE :"DBNAME" TO :"app_role";
GRANT USAGE ON SCHEMA public TO :"app_role";
GRANT SELECT, INSERT, TRUNCATE ON public.alerts TO :"app_role";
GRANT SELECT, INSERT, DELETE, TRUNCATE ON public.workload TO :"app_role";
GRANT USAGE ON SEQUENCE public.alerts_id_seq, public.workload_id_seq TO :"app_role";
