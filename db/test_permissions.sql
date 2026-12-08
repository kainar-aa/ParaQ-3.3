-- Execute as qor_warehouse in psql. The denied price command MUST produce 42501.
\set ON_ERROR_STOP off
\echo 'Warehouse: allowed stock update (rolled back)'
BEGIN;
UPDATE products SET stock=stock+1 WHERE sku='QOR-0001';
ROLLBACK;
\echo 'Warehouse: denied price update (expect 42501)'
BEGIN;
UPDATE products SET price=1 WHERE sku='QOR-0001';
\echo SQLSTATE :SQLSTATE
ROLLBACK;
