-- Read-only checks after applying V002_accounts.sql.
SELECT column_name FROM information_schema.columns
WHERE table_schema='public' AND table_name='users'
AND column_name IN ('account_reason','deleted_at') ORDER BY column_name;
SELECT has_column_privilege('qor_warehouse','public.products','price','UPDATE') AS warehouse_can_change_price,
       has_column_privilege('qor_warehouse','public.products','stock','UPDATE') AS warehouse_can_change_stock,
       has_column_privilege('qor_manager','public.products','price','UPDATE') AS manager_can_change_price,
       has_column_privilege('qor_manager','public.users','deleted_at','UPDATE') AS manager_can_soft_delete,
       has_column_privilege('qor_app','public.users','username','UPDATE') AS app_can_rename;
SELECT 'products' AS table_name,count(*) FROM public.products
UNION ALL SELECT 'users',count(*) FROM public.users
UNION ALL SELECT 'orders',count(*) FROM public.orders;
