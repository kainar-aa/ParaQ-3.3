-- Execute as qor_manager in psql. Roll back demo changes after observing audit.
\set ON_ERROR_STOP off
BEGIN;
UPDATE products SET price=price+1000 WHERE sku='QOR-0001';
SELECT action,db_user,old_value,new_value,created_at FROM audit_log WHERE action='PRICE' ORDER BY id DESC LIMIT 1;
ROLLBACK;
BEGIN;
UPDATE products SET stock=stock+1 WHERE sku='QOR-0001';
\echo SQLSTATE :SQLSTATE
ROLLBACK;
