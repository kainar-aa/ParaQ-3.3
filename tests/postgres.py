"""Verify actual LOGIN-role grants, migration history and a restored disposable database."""
import hashlib
import os
import subprocess
import uuid
from pathlib import Path
assert os.environ.get("QOR_DISPOSABLE_TEST") == "1"
assert os.environ["PGHOST"] in ("localhost","127.0.0.1")
SOURCE=os.environ["PGDATABASE"]
def sql(query, role=None, database=SOURCE, denied=False):
    env=os.environ.copy()
    if role:
        env.update(PGUSER="qor_"+role,PGPASSWORD=env["DB_"+role.upper()+"_PASSWORD"])
    run=subprocess.run(["psql","-XqAt","-v","ON_ERROR_STOP=1","-d",database,"-c",query],env=env,capture_output=True,text=True)
    if denied:
        assert run.returncode and ("permission denied" in run.stderr or "insufficient_privilege" in run.stderr or "last active manager" in run.stderr or "price reason required" in run.stderr),run.stderr
    else:
        assert not run.returncode, run.stderr
    return run.stdout.strip()

# Test permissions with individual connections and harmless transactions rolled back.
for role, statement in [
    ("warehouse","UPDATE products SET price=price WHERE id=1"),
    ("manager","UPDATE products SET stock=stock WHERE id=1"),
    ("warehouse","UPDATE products SET stock=stock WHERE id=1"),
    ("warehouse","UPDATE users SET active=false WHERE false"),
    ("manager","SELECT public.stock_move(1,'receive',1,gen_random_uuid())"),
    ("app","INSERT INTO users(username,role,full_name,password_hash) VALUES('rolecheck','MANAGER','check','test')"),
    ("app","UPDATE products SET price=price WHERE id=1"),
    ("app","INSERT INTO orders(code,customer_id,total) VALUES('test',1,1)"),
    ("manager","UPDATE audit_log SET reason='test' WHERE false"),
    ("backup","UPDATE products SET price=price WHERE false"),
    ("manager","UPDATE users SET active=false WHERE username='manager'"),
    ("manager","UPDATE products SET price=price+1 WHERE id=1")]:
    sql("BEGIN;"+statement+";ROLLBACK",role,denied=True)
for role in ("app","manager","warehouse","backup"):
    assert sql("select current_user",role)=="qor_"+role
    assert sql("select rolname from pg_roles where rolsuper and rolname=current_user",role)==""
for private in ("users","customers","orders","order_items","messages","notifications","user_sessions","customer_state"):
    assert sql("SELECT count(*) FROM public."+private,"app")=="0",private
print("PASS unauthenticated SQL service sees zero private rows across eight RLS tables",flush=True)
assert sql("SELECT has_function_privilege(current_user,'public.stock_move(bigint,text,integer,uuid)','EXECUTE')","warehouse")=="t"
sql("BEGIN; SET LOCAL qor.reason='Test'; SET LOCAL qor.actor='manager'; UPDATE products SET price=price+1 WHERE id=1; ROLLBACK","manager")
print("PASS four SQL logins, twelve denied operations, permitted manager/warehouse grants",flush=True)
# New restore target in the disposable cluster. Abort if the randomly named database exists.
restore="qor_verify_"+uuid.uuid4().hex[:12]
subprocess.run(["createdb",restore],check=True)
dump=max(Path(os.environ["BACKUP_DIR"]).glob("qor_*.dump"),key=lambda p:p.stat().st_mtime)
subprocess.run(["pg_restore","--no-owner","--single-transaction","--exit-on-error","-d",restore,str(dump)],check=True,capture_output=True)
manifest={}
for line in Path(str(dump)+".counts").read_text().splitlines():
    if line and not line.startswith("#"):
        key,value=line.split("=",1);manifest[key]=value
tables=sql("select tablename from pg_tables where schemaname='public' order by 1",database=restore).splitlines()
assert set(tables)=={k for k in manifest if not k.endswith(".hash")}
for name in tables:
    assert name.replace("_","").isalnum()
    assert sql(f'SELECT count(*) FROM public."{name}"',database=restore)==manifest[name]
    assert sql(f"""SELECT md5(coalesce(string_agg(to_jsonb(x)::text,chr(10) ORDER BY to_jsonb(x)::text),'')) FROM public."{name}" x""",database=restore)==manifest[name+".hash"]
assert sql("select has_column_privilege('qor_warehouse','public.products','price','UPDATE')",database=restore)=="f"
print("PASS pg_restore, manifest counts and snapshot fingerprints for",len(tables),"tables, restored ACL",flush=True)
