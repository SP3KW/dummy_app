\set ON_ERROR_STOP on
-- Run in psql as a PostgreSQL administrator, outside a transaction.
SELECT format('CREATE ROLE %I LOGIN', :'app_role')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname=:'app_role') \gexec
SELECT format('CREATE DATABASE %I', :'lab_db')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname=:'lab_db') \gexec
