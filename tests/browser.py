"""Real Chromium checks. Start inside the disposable acceptance runner."""
import os
import secrets
from pathlib import Path
from playwright.sync_api import sync_playwright, expect
assert os.environ.get("QOR_DISPOSABLE_TEST")=="1"
base="http://127.0.0.1:"+str(int(os.environ["PORT"]))
with sync_playwright() as playwright:
    browser=playwright.chromium.launch(executable_path=os.environ.get("CHROME_BIN") or None,args=["--no-sandbox","--disable-dev-shm-usage"])
    page=browser.new_page();errors=[]
    page.on("pageerror",lambda e:errors.append(str(e)))
    page.on("response",lambda response: print("HTTP",response.status,response.url.split("?")[0],flush=True) if response.status>=400 else None)
    page.set_default_timeout(6000)
    def click(action, identifier=None):
        selector=f'[data-act="{action}"]'+(f'[data-id="{identifier}"]' if identifier is not None else "")
        page.locator(selector).first.click()
    def fits():
        dimensions=page.evaluate("({width:innerWidth,actual:document.documentElement.scrollWidth})")
        assert dimensions["actual"]<=dimensions["width"]+1,(dimensions,page.evaluate("Array.from(document.querySelectorAll('*')).filter(x=>x.getBoundingClientRect().right>innerWidth+1).map(x=>[x.tagName,x.className,x.id,Math.round(x.getBoundingClientRect().right)]).slice(0,14)"))
    def visit(p):
        click("nav",p)
        page.wait_for_timeout(240)
        fits()
    total_products=page.request.get(base+"/api/catalog?size=1").json()["total"]
    for width in (360,768,1440):
        page.set_viewport_size({"width":width,"height":900})
        page.goto(base);page.locator(".hero-search").wait_for()
        for language in ("kk","ru","en"):
            page.select_option("#lang",language)
            for theme in ("light","dark","system"):
                page.select_option("#theme",theme)
                page.wait_for_timeout(50);fits()
        visit("catalog")
        assert page.locator(".product").count()==12
        click("catalogPage",2);expect(page.locator(".product")).to_have_count(min(12,total_products-12))
        click("filterReset");expect(page.locator(".product")).to_have_count(12);page.locator('form[data-form="filter"] input[name="q"]').fill("Galaxy")
        page.locator('form[data-form="filter"] button[type="submit"]').click()
        expect(page.locator(".product h3").first).to_contain_text("Galaxy")
        click("detail");page.locator("#detailqty").wait_for();fits()
        click("addDetail");visit("cart");page.locator("select[name=fulfillment]").select_option("pickup")
        assert not page.locator('input[name=address]').is_visible()
        visit("support");page.locator('form[data-form="guestTicket"]').wait_for()
        visit("login");visit("recovery");page.locator('form[data-form="requestReset"]').wait_for()
        page.evaluate("localStorage.clear()")
    print("PASS Chromium storefront at 360, 768 and 1440 px; KZ/RU/EN; light/dark/system; filters, product, cart and recovery",flush=True)
    page.goto(base+"#catalog");page.locator(".product").first.wait_for()
    page.locator('[data-act="add"]:not([disabled])').first.click()
    visit("login");visit("register")
    name="ui_"+secrets.token_hex(4);pw=secrets.token_urlsafe(13)
    reg=page.locator('form[data-form="register"]')
    for key,val in dict(username=name,password=pw,password_confirm=pw,full_name="UI customer",phone="+77000000012").items():reg.locator(f'[name="{key}"]').fill(val)
    reg.locator('button[type=submit]').click()
    login_form=page.locator('form[data-form="login"]');login_form.locator('[name=username]').fill(name);login_form.locator('[name=password]').fill(pw);login_form.locator('button[type=submit]').click()
    page.locator(".hero").wait_for();visit("cart")
    checkout=page.locator('form[data-form="checkout"]')
    checkout.locator('[name=fulfillment]').select_option("pickup");checkout.locator('button[type=submit]').click()
    expect(page.locator("#track-result")).to_contain_text("QOR-")
    visit("profile");expect(page.locator("main")).to_contain_text("QOR-")
    visit("messages");page.locator('form[data-form="newChat"]').locator("xpath=..").locator("summary").click()
    form=page.locator('form[data-form="newChat"]');form.locator('[name=subject]').fill("Question");literal="O'Brien <b>literal</b>";form.locator('[name=body]').fill(literal);form.locator("button[type=submit]").click()
    expect(page.locator(".bubble p")).to_have_text(literal);assert page.locator(".bubble p b").count()==0
    visit("profile");click("logout");page.locator(".hero").wait_for()
    print("PASS browser registration, guest cart merge, customer checkout, order history, literal text in chat",flush=True)
    for role in ("manager","warehouse"):
        page.set_viewport_size({"width":1440,"height":900})
        page.goto(base+"/?login=1");page.locator('form[data-form="login"]').wait_for()
        page.locator('form[data-form="login"] input[name=username]').fill(role)
        page.locator("#login-password").fill(os.environ[role.upper()+"_INIT_PASSWORD"])
        page.locator('form[data-form="login"] button[type=submit]').click()
        try: page.locator(".staff-layout").wait_for()
        except Exception:
            print("Login UI:",page.locator("#toast").inner_text(),errors,flush=True);raise
        for width in (360,768,1440):
            page.set_viewport_size({"width":width,"height":900})
            for k in (["dashboard","products","brands","stock","orders","returnRequests","users","staff","messages","notifications","recoveryQueue","reports","security","backup","settings"] if role=="manager" else ["dashboard","stock","orders","inventory","damaged","movements","messages","notifications","settings"]):
                visit(k)
                assert page.locator(".staff-main").inner_text().strip(),(role,k)
                assert page.locator("button.active[data-id='"+k+"']").count(),(role,k,page.locator("#toast").inner_text())
        if role=="manager":
            visit("products");click("photos");upload=page.locator('form[data-form="uploadPhoto"]')
            # Build a standards-compliant PNG in memory, without an image dependency.
            import zlib,struct
            def chunk(tag,data):return struct.pack(">I",len(data))+tag+data+struct.pack(">I",zlib.crc32(tag+data))
            png=bytes.fromhex("89504e470d0a1a0a")+chunk(b"IHDR",struct.pack(">IIBBBBB",1,1,8,2,0,0,0))+chunk(b"IDAT",zlib.compress(bytes([0,1,2,3])))+chunk(b"IEND",b"")
            upload.locator("input[type=file]").set_input_files({"name":"photo.png","mimeType":"image/png","buffer":png})
            upload.locator("button[type=submit]").click()
            remove=page.locator('[data-act="removePhoto"]');remove.wait_for()
            image_id=remove.get_attribute("data-id").split(":")[1]
            served=page.request.get(base+"/api/images/"+image_id)
            assert served.ok and served.headers["content-type"].startswith("image/jpeg") and served.body()[:2]==bytes([255,216])
            page.once("dialog",lambda d:d.accept());remove.click();expect(remove).to_have_count(0)
            click("closeModal")
            print("PASS browser upload, JPEG re-encoding, serving and removal of gallery photo",flush=True)
        click("logout");page.locator(".hero").wait_for()
        print("PASS Chromium role navigation and layout:",role,flush=True)
    assert not errors,errors
    browser.close()
