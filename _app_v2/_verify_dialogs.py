import json, time
from playwright.sync_api import sync_playwright

C = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
B = "https://lenscabin.com/storeapp"


def q(page, v):
    page.goto(B + "/%s?v=%d" % (v, int(time.time() * 1000)), wait_until="load")
    page.wait_for_timeout(2000)


with sync_playwright() as p:
    b = p.chromium.launch(executable_path=C, headless=True,
                          args=["--no-sandbox", "--disable-gpu", "--disable-dev-shm-usage", "--no-zygote"])
    ctx = b.new_context(viewport={"width": 390, "height": 844}, device_scale_factor=2)
    pg = ctx.new_page()
    errs = []
    pg.on("pageerror", lambda e: errs.append(str(e)))
    pg.goto(B + "/login.html", wait_until="load")
    pg.fill("#u", "li"); pg.fill("#p", "123123"); pg.click("#go"); pg.wait_for_timeout(2500)

    out = {}

    def probe(sel_js, label, page_url, shot=None):
        q(pg, page_url)
        clicked = pg.evaluate("""(js) => { try { var b = eval(js); if (!b) return null; b.click(); return true; } catch(e) { return 'ERR:'+e.message; } }""", sel_js)
        pg.wait_for_timeout(900)
        info = {
            "clicked": clicked,
            "prompt": pg.evaluate("() => {var e=document.getElementById('_appPrompt'); return e?document.querySelector('#_appPrompt div div').textContent.trim().slice(0,20):null}"),
            "confirm": pg.evaluate("() => {var e=document.getElementById('_appConfirm'); return e?document.querySelector('#_appConfirm div div').textContent.trim().slice(0,20):null}"),
            "input": pg.evaluate("() => {var i=document.getElementById('_apIn'); return i?{tag:i.tagName,val:i.value}:null}"),
        }
        # 取消（不能留在遮罩上）
        pg.evaluate("""() => {var a=document.getElementById('_apCancel'); if(a){a.click();return;}
                              var c=document.getElementById('_acNo'); if(c) c.click();}""")
        pg.wait_for_timeout(350)
        info["closed"] = pg.evaluate("() => !document.getElementById('_appPrompt') && !document.getElementById('_appConfirm')")
        info["url_kept"] = pg.url.split("/")[-1].split("?")[0]
        if shot:
            pg.screenshot(path="/tmp/_nav_shots/" + shot + ".png")
        out[label] = info

    probe("""[...document.querySelectorAll('.rowitem')].find(e=>e.textContent.indexOf('库存速查')>=0)""",
          "me_库存速查", "me.html", "ap_inventory")

    probe("""document.getElementById('btnLogout')""", "me_退出登录", "me.html", "ac_logout")

    probe("""[...document.querySelectorAll('.rc .b')].find(e=>e.textContent.trim()==='认领')""",
          "records_认领", "records.html")

    probe("""[...document.querySelectorAll('button,.b')].find(e=>/分配/.test(e.textContent))""",
          "processing_分配", "processing.html")

    probe("""[...document.querySelectorAll('.b')].find(e=>e.textContent.trim()==='驳回')""",
          "fission_驳回", "fission.html")

    probe("""document.querySelector('[onclick*="mkProd"]')""", "order_新建商品", "order.html", "ap_mkprod")

    out["pageerrors"] = errs[:5] or "(none)"
    print(json.dumps(out, ensure_ascii=False, indent=2))
    b.close()
