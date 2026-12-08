"""Migrate a populated v1 schema in a fresh database, preserving an outstanding reservation."""
import os,subprocess,uuid
assert os.environ.get("QOR_DISPOSABLE_TEST")=="1" and os.environ["PGHOST"]=="127.0.0.1"
target="qor_legacy_"+uuid.uuid4().hex[:10]
subprocess.run(["createdb",target],check=True)
def psql(*args):
    return subprocess.run(["psql","-XqAt","-d",target,"-v","ON_ERROR_STOP=1",*args],check=True,text=True,capture_output=True).stdout.strip()
psql("-f","db/01_schema.sql");psql("-f","db/02_seed.sql")
psql("-c","""BEGIN;
 INSERT INTO customers(full_name,phone,address) VALUES('Legacy fixture','+77000000000','Fixture');
 INSERT INTO orders(code,customer_id,total) SELECT 'LEGACY-RESERVE',c.id,p.price FROM customers c CROSS JOIN products p WHERE p.id=1;
 INSERT INTO order_items(order_id,product_id,product_name,quantity,unit_price) SELECT o.id,p.id,p.name,1,public.reserve_product(p.id,1) FROM orders o CROSS JOIN products p WHERE p.id=1;
 COMMIT;""")
snapshot="SELECT o.code,o.status,o.total,i.unit_price,p.stock,p.reserved FROM orders o JOIN order_items i ON i.order_id=o.id JOIN products p ON p.id=i.product_id"
before=psql("-c",snapshot)
psql("-f","db/migrations/V002_accounts.sql");psql("-f","db/upgrade.sql");psql("-f","db/upgrade.sql")
assert psql("-c",snapshot)==before
assert psql("-c","SELECT count(*) FROM order_history WHERE status='NEW'")=="1"
assert psql("-c","SELECT string_agg(version::text,',' ORDER BY version) FROM qor_migrations")=="3,4,5"
print("PASS upgrade and rerun on populated v1/v2 schema; historical unit price, customer order and open reserve preserved")
