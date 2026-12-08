\set ON_ERROR_STOP on
SELECT current_database(),current_user,current_setting('server_version') AS server_version;
SELECT t.name,to_regclass('public.'||t.name) AS existing FROM unnest(ARRAY['users','products','customers','orders','order_items','audit_log','security_log']) AS t(name);
SELECT tablename,tableowner FROM pg_tables WHERE schemaname='public' ORDER BY tablename;
SELECT rolname,rolsuper,rolcreatedb,rolcreaterole,rolbypassrls FROM pg_roles WHERE rolname IN('qor_app','qor_manager','qor_warehouse','qor_backup');
SELECT member.rolname AS member,parent.rolname AS inherits FROM pg_auth_members m JOIN pg_roles member ON member.oid=m.member JOIN pg_roles parent ON parent.oid=m.roleid WHERE member.rolname IN('qor_app','qor_manager','qor_warehouse','qor_backup');
SELECT count(*) AS duplicate_normalized_logins FROM (SELECT lower(username) FROM public.users GROUP BY 1 HAVING count(*)>1) collisions;
SELECT count(*) AS invalid_stock FROM public.products WHERE stock<reserved OR reserved<0 OR damaged<0;
