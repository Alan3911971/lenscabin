import json, time
from playwright.sync_api import sync_playwright

C = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
B = "https://lenscabin.com/storeapp"

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=C, headless=True,
                          args=["--no-sandbox", "--disable-gpu", "--disable-dev-shm-usage", "--no-zygote"])
    ctx = b.new_context(viewport={"width": 390, "height": 844})
    pg = ctx.new_page()
    errs = []
    pg.on("pageerror", lambda e: errs.append(str(e)))
    reqs = []
    pg.on("request", lambda r: reqs.append(r.url) if "/merchant/api/app/" in r.url else None)

    pg.goto(B + "/login.html", wait_until="load")
    pg.fill("#u", "li"); pg.fill("#p", "123123"); pg.click("#go")
    pg.wait_for_timeout(2500)

    out = {}

    # ---------- ship: 一键全扫 ----------
    pg.goto(B + "/ship.html?v=%d" % int(time.time() * 1000), wait_until="load")
    pg.wait_for_timeout(2500)
    out["ship_scanAll_type"] = pg.evaluate("() => typeof window.scanAll")
    out["ship_go_onclick"] = pg.evaluate("""() => {
        var g = document.querySelector('.gh .go'); return g ? g.getAttribute('onclick') : null; }""")
    out["ship_cnt_before"] = pg.evaluate("() => {var e=document.getElementById('scanCnt');return e?e.textContent:null}")
    out["ship_steps_before"] = pg.evaluate("""() => [...document.querySelectorAll('.scan-step')]
        .map(e => e.className.replace('scan-step','').trim() || 'ok')""")
    pg.evaluate("() => window.scanAll()")
    pg.wait_for_timeout(600)
    out["ship_cnt_after"] = pg.evaluate("() => {var e=document.getElementById('scanCnt');return e?e.textContent:null}")
    out["ship_steps_after"] = pg.evaluate("""() => [...document.querySelectorAll('.scan-step')]
        .map(e => e.className.replace('scan-step','').trim())""")
    out["ship_hint"] = pg.evaluate("""() => {var e=document.getElementById('scHint');
        return e ? e.textContent.trim().slice(0,60) : null}""")

    # ---------- todo: 搜索 + 通知取镜 ----------
    pg.goto(B + "/todo.html?v=%d" % int(time.time() * 1000), wait_until="load")
    pg.wait_for_timeout(2500)
    out["todo_search_btn_onclick"] = pg.evaluate("""() => {
        var b=document.querySelector('.nav .abtn'); return b?b.getAttribute('onclick'):null }""")

    # 取一笔真实订单作为搜索关键词
    okw = pg.evaluate("""async () => {
        var r = await AppApi.orders({ size: 1 });
        var o = (r && r.list && r.list[0]) || null;
        return o ? {id:o.id, kw:(o.consumerPhone||o.consumerName||o.orderNo||''), name:o.consumerName, no:o.orderNo} : null;
    }""")
    out["seed_order"] = okw

    pg.evaluate("() => window.openSearch()")
    pg.wait_for_timeout(400)
    out["sheet_title"] = pg.evaluate("""() => {var h=document.querySelector('.ts-hd b');return h?h.textContent:null}""")
    if okw and okw.get("kw"):
        pg.fill("#tsQ", str(okw["kw"]))
        pg.wait_for_timeout(1800)
        out["search_rows"] = pg.evaluate("() => document.querySelectorAll('.ts-row').length")
        out["search_first"] = pg.evaluate("""() => {var r=document.querySelector('.ts-row');
            return r ? r.textContent.replace(/\\s+/g,' ').trim().slice(0,90) : null}""")
        out["search_req_hit"] = any("/merchant/api/app/orders" in u and "keyword" in u for u in reqs)

    # 通知取镜
    if okw:
        pg.evaluate("(id) => { window.closeSheet && window.closeSheet(); window.notifyPickup(id); }", okw["id"])
        pg.wait_for_timeout(1800)
        out["np_title"] = pg.evaluate("""() => {var h=document.querySelector('.ts-hd b');return h?h.textContent:null}""")
        out["np_kv"] = pg.evaluate("""() => [...document.querySelectorAll('.ts-kv')]
            .map(e => e.textContent.replace(/\\s+/g,' ').trim())""")
        out["np_has_tel"] = pg.evaluate("""() => {var a=document.getElementById('tsCall');
            return a ? a.getAttribute('href') : null}""")
        out["np_notice_head"] = pg.evaluate("""() => {var e=document.querySelector('.ts-info');
            return e ? e.textContent.slice(0,50) : null}""")
        out["np_copy_btn"] = pg.evaluate("""() => {var e=document.getElementById('tsCopy');
            return e ? e.textContent : null}""")

    out["pageerrors"] = errs or "(none)"
    print(json.dumps(out, ensure_ascii=False, indent=2))
    b.close()
