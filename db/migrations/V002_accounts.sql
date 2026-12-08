-- Apply as neondb_owner to the existing QOR Mobile database ONLY.
-- No tables or existing records are deleted. Re-runnable.
BEGIN;
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS account_reason text NOT NULL DEFAULT '';
ALTER TABLE public.users ADD COLUMN IF NOT EXISTS deleted_at timestamptz;
GRANT UPDATE(username) ON public.users TO qor_app;
GRANT UPDATE(account_reason,deleted_at) ON public.users TO qor_manager;
GRANT INSERT ON public.security_log TO qor_manager;
GRANT USAGE,SELECT ON SEQUENCE public.security_log_id_seq TO qor_manager;
CREATE INDEX IF NOT EXISTS users_role_active_idx ON public.users(role,active);
CREATE INDEX IF NOT EXISTS security_log_action_time_idx ON public.security_log(action,created_at DESC);
COMMIT;
