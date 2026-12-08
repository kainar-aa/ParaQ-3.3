"""Run only through scripts/test-local.sh against its disposable localhost instance."""
import concurrent.futures
import http.cookiejar
import io
import json
import os
import secrets
import urllib.error
import urllib.parse
import urllib.request
import uuid
import zipfile

assert os.environ.get("QOR_DISPOSABLE_TEST") == "1", "Use the disposable test runner"
BASE = "http://127.0.0.1:" + str(int(os.environ["PORT"]))


class Client:
    def __init__(self):
        jar = http.cookiejar.CookieJar()
        self.http = urllib.request.build_opener(urllib.request.ProxyHandler({}), urllib.request.HTTPCookieProcessor(jar))
        self.token = self.call("GET", "/api/session")["csrf"]

    def call(self, method, path, data=None, expected=200, form=False, csrf=True):
        body = (urllib.parse.urlencode(data).encode() if form else json.dumps(data).encode()) if data is not None else None
        headers = {"Content-Type": "application/x-www-form-urlencoded" if form else "application/json"}
        if csrf and method != "GET":
            headers["X-CSRF-TOKEN"] = self.token
        request = urllib.request.Request(BASE + path, data=body, headers=headers, method=method)
        try:
            result = self.http.open(request, timeout=30)
        except urllib.error.HTTPError as exc:
            result = exc
        with result:
            raw = result.read()
            assert result.status in (expected if isinstance(expected, tuple) else (expected,)), (method, path, expected, result.status, raw[:180] if result.status >= 400 else "")
            if "json" in result.headers.get("Content-Type", "") and raw:
                return json.loads(raw)
            return raw

    def login(self, username, password):
        self.call("POST", "/login", {"username": username, "password": password}, form=True)
        state = self.call("GET", "/api/session")
        self.token = state["csrf"]
        return state["user"]


def new_order(product, fulfillment="pickup"):
    return {"request_id": str(uuid.uuid4()), "full_name": "Test customer", "phone": "+77000000012", "address": "Test address",
            "fulfillment": fulfillment, "payment": "cash", "comment": "", "items": [{"id": product, "quantity": 1}]}


def run():
    guest, customer, manager, wh = (Client() for _ in range(4))
    login = "test_" + secrets.token_hex(4)
    password = secrets.token_urlsafe(14)
    reg = dict(username=login, password=password, password_confirm=password, full_name="Test customer", phone="+77000000012")
    customer.call("POST", "/api/register", dict(reg, password_confirm=""), expected=400)
    customer.call("POST", "/api/register", dict(reg, role="MANAGER"))
    customer.call("POST", "/api/register", reg, expected=409)
    u = customer.login(login.upper(), password)
    assert u["role"] == "CUSTOMER"
    assert manager.login("manager", os.environ["MANAGER_INIT_PASSWORD"])["role"] == "MANAGER"
    assert wh.login("warehouse", os.environ["WAREHOUSE_INIT_PASSWORD"])["role"] == "WAREHOUSE"
    guest.call("GET", "/api/manager/overview", expected=401)
    wh.call("GET", "/api/manager/products", expected=403)
    customer.call("POST", "/api/profile/notifications/read", {}, expected=403, csrf=False)
    print("PASS registration, unique login, password confirmation, roles, guests, CSRF", flush=True)

    catalog = guest.call("GET", "/api/catalog?brand=Apple&size=2&sort=asc")
    assert catalog["total"] >= 2 and len(catalog["rows"]) == 2
    pid = catalog["rows"][0]["id"]
    def product(client=manager):
        return next(x for x in client.call("GET", "/api/"+("manager" if client is manager else "warehouse")+"/products") if x["id"]==pid)
    p = product(); original_price = p["price"]
    cmd = dict(request_id=str(uuid.uuid4()), op="receive", quantity=2, reason="Test delivery")
    wh.call("POST", f"/api/warehouse/products/{pid}/stock", cmd)
    wh.call("POST", f"/api/warehouse/products/{pid}/stock", cmd)
    assert product()["stock"] == p["stock"] + 2
    wh.call("POST", f"/api/warehouse/products/{pid}/stock", dict(cmd, quantity=8), expected=409)
    for operation in ("damage","repair","count"):
        wh.call("POST",f"/api/warehouse/products/{pid}/stock",dict(cmd,op=operation,request_id=str(uuid.uuid4()),quantity=product()["stock"] if operation=="count" else 1))
    ck = new_order(pid); ck["price"]=1
    first = customer.call("POST", "/api/orders", ck)
    assert first["total"] == original_price and len(first["code"]) >= 32
    assert customer.call("POST", "/api/orders", ck) == first
    customer.call("POST", "/api/orders", dict(ck,payment="terminal"), expected=409)
    o = customer.call("GET", "/api/profile/orders")[0]
    order_id = o["id"]; stock = product()
    assert stock["reserved"] == p["reserved"]+1
    wh.call("PUT", f"/api/manager/products/{pid}", p, expected=403)
    manager.call("PUT", f"/api/manager/products/{pid}", dict(p,price=original_price+1,reason="Test price"))
    assert customer.call("GET", "/api/profile/orders")[0]["total"] == original_price
    def status(value, expected=200, damaged=False):
        return wh.call("POST", f"/api/warehouse/orders/{order_id}/status", {"status":value,"damaged":damaged}, expected)
    status("SHIPPED",409)
    for s in ("PREPARING","READY","COMPLETED"):status(s)
    assert product()["stock"]==stock["stock"]-1 and product()["reserved"]==p["reserved"]
    status("COMPLETED",409)
    customer.call("POST",f"/api/profile/orders/{order_id}/action",{"op":"return","reason":"Test inspection"})
    ret = manager.call("GET","/api/manager/returns")[0]
    manager.call("POST",f"/api/manager/returns/{ret['id']}",{"approve":True})
    status("RETURNED",damaged=True);status("RETURNED",409)
    assert product()["damaged"] == stock["damaged"]+1
    print("PASS inventory commands, idempotent checkout, server price, pickup and inspected return", flush=True)

    guest_order = guest.call("POST","/api/orders",new_order(pid,"delivery"))
    track_data={"code":guest_order["code"],"phone":reg["phone"]}
    guest.call("POST","/api/track",dict(track_data,phone="+77000000013"),expected=404)
    tracked=guest.call("POST","/api/track",track_data)
    order_id=tracked["id"]; before=product()
    for s in ("PREPARING","READY","SHIPPED","COMPLETED"):status(s)
    assert product()["stock"]==before["stock"]-1
    customer.call("POST",f"/api/profile/orders/{order_id}/action",{"op":"cancel"},expected=409)
    third=customer.call("POST","/api/orders",new_order(pid))
    oid=customer.call("POST","/api/track",dict(track_data,code=third["code"]))["id"]
    customer.call("POST",f"/api/profile/orders/{oid}/action",{"op":"cancel"})
    assert product()["reserved"] == p["reserved"]
    print("PASS guest tracking, delivery, ownership, cancellation, single stock debit", flush=True)

    merge={"cart":{str(pid):2},"favorites":[pid],"recent":[pid],"merge_id":str(uuid.uuid4())}
    for _ in range(2):
        assert json.loads(customer.call("PUT","/api/profile/state",merge)["cart"])[str(pid)]==2
    customer.call("POST","/api/profile/addresses",{"label":"Home","address":"Test"})
    customer.call("PUT","/api/profile/preferences",{"language":"ru","theme":"dark"})
    customer.call("PUT","/api/profile/details",dict(reg,old=password,address="Test"))
    conv=customer.call("POST","/api/profile/chats",{"target":"WAREHOUSE","subject":"Order question","body":"Pickup time?","order_id":oid})["id"]
    assert wh.call("GET","/api/profile/chats")[0]["unread"]==1
    msg=wh.call("GET",f"/api/profile/chats/{conv}/messages")[0]
    wh.call("POST",f"/api/profile/chats/{conv}/read",{"last":msg["id"]})
    wh.call("POST",f"/api/profile/chats/{conv}/messages",{"body":"Ready for collection"})
    assert len(customer.call("GET",f"/api/profile/chats/{conv}/messages"))==2
    manager.call("GET",f"/api/profile/chats/{conv}/messages",expected=404)
    customer.call("POST",f"/api/profile/chats/{conv}/close")
    ticket=guest.call("POST","/api/support",{"subject":"Help","body":"I need support"})["id"]
    manager.call("POST",f"/api/manager/support/{ticket}",{"body":"Visit the store"})
    assert guest.call("POST","/api/support/status",{"id":ticket})["reply"]=="Visit the store"
    customer.call("POST","/api/profile/notifications/read")
    notices=customer.call("GET","/api/profile/notifications")
    assert notices and all(n["read_at"] for n in notices)
    print("PASS account storage, merged cart, preferences, support, chat ACL, notifications", flush=True)

    other=Client();other.login(login,password)
    customer.call("DELETE","/api/profile/sessions/others")
    other.call("GET","/api/profile/orders",expected=401)
    state_url=f"/api/manager/users/{u['id']}/state"
    manager.call("POST",state_url,{"operation":"block","reason":"Test","confirm":True})
    customer.call("GET","/api/profile/orders",expected=401)
    manager.call("POST",state_url,{"operation":"unblock","reason":"Test","confirm":True})
    customer=Client();customer.login(login,password)
    reset=guest.call("POST","/api/recovery",{"username":login})["id"]
    code=manager.call("POST",f"/api/manager/recovery/{reset}",{"approve":True,"verified":True,"reason":"Identity checked"})["code"]
    newpass=secrets.token_urlsafe(15)
    complete={"code":code,"password":newpass,"password_confirm":newpass}
    guest.call("POST",f"/api/recovery/{reset}/complete",dict(complete,code="incorrect"),expected=400)
    guest.call("POST",f"/api/recovery/{reset}/complete",complete)
    guest.call("POST",f"/api/recovery/{reset}/complete",complete,expected=400)
    customer.call("GET","/api/profile/orders",expected=401)
    customer=Client();customer.login(login,newpass)
    customer.call("POST","/api/profile/username",{"username":login+"x","old":newpass})
    customer=Client();customer.login(login+"x",newpass)
    customer.call("POST","/api/profile/password",{"password":password,"password_confirm":password,"old":newpass})
    customer=Client();customer.login(login+"x",password)
    print("PASS block/unblock, session revocation, verified one-use recovery, login/password changes",flush=True)

    for path in ["/api/manager/report?lang=ru","/api/warehouse/export?lang=kk"]:
        book=(wh if "warehouse" in path else manager).call("GET",path)
        with zipfile.ZipFile(io.BytesIO(book)) as z:assert "xl/workbook.xml" in z.namelist() and z.testzip() is None
    assert manager.call("GET","/api/manager/overview")["sales"] >= 1
    movement=wh.call("GET","/api/warehouse/movements");assert movement
    assert any(r["action"]=="PRICE" and r["reason"]=="Test price" for r in manager.call("GET","/api/manager/audit"))
    last_pid=guest.call("GET","/api/catalog?size=1&sort=desc")["rows"][0]["id"]
    wh.call("POST",f"/api/warehouse/products/{last_pid}/stock",dict(cmd,op="count",quantity=1,request_id=str(uuid.uuid4())))
    def parallel_checkout(_):
        client=Client()
        result=client.call("POST","/api/orders",new_order(last_pid),expected=(200,409))
        return "code" in result
    with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool: assert sum(pool.map(parallel_checkout,range(2)))==1
    invalid=Client()
    for i in range(6): invalid.call("POST","/login",dict(username="absent-"+login,password="invalid"),expected=401 if i<5 else 429,form=True)
    print("PASS XLSX, metrics, price audit, concurrent last item, login throttling",flush=True)
    from datetime import date
    from datetime import datetime
    from zoneinfo import ZoneInfo
    end=datetime.now(ZoneInfo("Asia/Almaty")).date().isoformat()
    data=manager.call("GET",f"/api/manager/analytics?from={end}&to={end}")
    assert data["current"]["sales"]>=1 and data["brands"] and data["trend"]
    assert manager.call("GET","/api/manager/stock-trend")
    archive=manager.call("GET","/api/manager/archive")
    assert len(archive)>=2 and len({r["day"] for r in archive})==len(archive)
    archived=manager.call("GET","/api/manager/report?archived="+archive[0]["day"]+"&lang=en")
    assert zipfile.is_zipfile(io.BytesIO(archived))
    print("PASS sales analytics, stock trend, scheduled catch-up and archived XLSX",flush=True)
    # A mixed condition return of two units goes back to good and damaged stock in one transaction.
    stock_start=product()
    multi=new_order(pid);multi["items"][0]["quantity"]=2
    created=guest.call("POST","/api/orders",multi)
    order_id=guest.call("POST","/api/track",dict(track_data,code=created["code"]))["id"]
    for step in ("PREPARING","READY","COMPLETED"):status(step)
    manager.call("POST",f"/api/manager/orders/{order_id}/service",{"op":"return","reason":"Guest requested inspection"})
    ret=manager.call("GET","/api/manager/returns")[0]
    manager.call("POST",f"/api/manager/returns/{ret['id']}",{"approve":True})
    wh.call("POST",f"/api/warehouse/orders/{order_id}/inspect",{str(pid):3},expected=409)
    wh.call("POST",f"/api/warehouse/orders/{order_id}/inspect",{str(pid):1})
    assert product()["stock"]==stock_start["stock"]-1 and product()["damaged"]==stock_start["damaged"]+1
    # Product creation, archive and restore, vendor label, and role-specific support conversations.
    pp=dict(p,name="Fixture phone",brand="FixtureBrand",price=100000,ram="8 GB",warranty="Test coverage",box_contents="Test package")
    manager.call("POST","/api/manager/products",pp)
    new_pid=next(x["id"] for x in manager.call("GET","/api/manager/products") if x["name"]=="Fixture phone")
    manager.call("POST","/api/manager/brands",{"brand":"FixtureBrand","name":"FixtureLabel","reason":"Rename test"})
    manager.call("POST",f"/api/manager/products/{new_pid}/archive",{"active":False})
    assert not guest.call("GET",f"/api/catalog?ids={new_pid}")["rows"]
    manager.call("POST",f"/api/manager/products/{new_pid}/archive",{"active":True})
    assert guest.call("GET",f"/api/catalog?ids={new_pid}")["rows"][0]["brand"]=="FixtureLabel"
    for owner,recipient,target in ((customer,manager,"MANAGER"),(manager,wh,"WAREHOUSE")):
        conv=owner.call("POST","/api/profile/chats",{"target":target,"subject":"Test support","body":"Hello"})["id"]
        recipient.call("POST",f"/api/profile/chats/{conv}/messages",{"body":"Received"})
        assert len(owner.call("GET",f"/api/profile/chats/{conv}/messages"))==2
    print("PASS mixed-condition return, product and brand management, all three chat directions",flush=True)
    dump=manager.call("POST","/api/manager/backups")
    assert dump["bytes"]>0
    print("PASS pg_dump snapshot via manager panel",flush=True)

if __name__=="__main__":
    run()
