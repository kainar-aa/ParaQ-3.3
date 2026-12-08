\set ON_ERROR_STOP on
SELECT pg_advisory_lock(736522029);
\ir migrations/V002_accounts.sql
SELECT to_regclass('public.qor_migrations') IS NULL AS needs_v3 \gset
\if :needs_v3
\ir migrations/V003_operations.sql
\endif
SELECT NOT EXISTS(SELECT FROM public.qor_migrations WHERE version=4) AS needs_v4 \gset
\if :needs_v4
\ir migrations/V004_private_rows.sql
\endif
SELECT NOT EXISTS(SELECT FROM public.qor_migrations WHERE version=5) AS needs_v5 \gset
\if :needs_v5
\ir migrations/V005_service.sql
\endif
SELECT pg_advisory_unlock(736522029);
