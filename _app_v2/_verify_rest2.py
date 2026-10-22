import json, time
from playwright.sync_api import sync_playwright

C = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
B = "https://lenscabin.com/storeapp"

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=C, headless=True,
                          args=["--no-sandbox", "--disable-gpu", "--disable-dev-shm-usage", "--no-zygote"])
    pg = b.new_context(viewport={"width": 390, "height": 844}).new_page()
    errs = []
    pg.on("pageerror", lambda e: errs.append(str(e)))
    pg.goto(B + "/login.html", wait_until="load")
    pg.fill("#u", "li"); pg.fill("#p", "123123"); pg.click("#go"); pg.wait_for_timeout(2500)

    out = {}
    # 找一笔待发货订单
    oid = pg.evaluate("""async () => {
        var r = await AppApi.todo();
        var l = (r && r.pendingDeliveryList) || [];
        return l.length ? l[0].id : null;
    }""")
    out["pending_delivery_id"] = oid

    if oid:
        pg.goto(B + "/ship.html?id=%s&v=%d" % (oid, int(time.time() * 1000)), wait_until="load")
        pg.wait_for_timeout(3000)
        out["steps_before"] = pg.evaluate("""() => [...document.querySelectorAll('.scan-step')]
            .map(e => (e.className.match(/\\b(ok|wait|no)\\b/)||['?'])[0])""")
        out["cnt_before"] = pg.evaluate("() => {var e=document.getElementById('scanCnt');return e?e.textContent:null}")
        pg.evaluate("() => window.scanAll()")
        pg.wait_for_timeout(800)
        out["steps_after"] = pg.evaluate("""() => [...document.querySelectorAll('.scan-step')]
            .map(e => (e.className.match(/\\b(ok|wait|no)\\b/)||['?'])[0])""")
        out["cnt_after"] = pg.evaluate("() => {var e=document.getElementById('scanCnt');return e?e.textContent:null}")
        out["shipbtn"] = pg.evaluate("""() => {var g=document.getElementById('shipGo');
            return g ? {txt:g.textContent.trim(), bg:getComputedStyle(g).backgroundColor, color:getComputedStyle(g).color} : null}""")

    # 待办搜索状态中文
    pg.goto(B + "/todo.html?v=%d" % int(time.time() * 1000), wait_until="load")
    pg.wait_for_timeout(2200)
    kw = pg.evaluate("""async () => { var r = await AppApi.orders({size:1});
        var o = (r&&r.list&&r.list[0])||null; return o ? (o.consumerPhone||o.consumerName) : null; }""")
    pg.evaluate("() => window.openSearch()")
    pg.wait_for_timeout(300)
    pg.fill("#tsQ", str(kw))
    pg.wait_for_timeout(1800)
    out["search_first"] = pg.evaluate("""() => {var r=document.querySelector('.ts-row');
        return r ? r.textContent.replace(/\\s+/g,' ').trim().slice(0,90) : null}""")
    out["pageerrors"] = errs or "(none)"
    print(json.dumps(out, ensure_ascii=False, indent=2))
    b.close()
