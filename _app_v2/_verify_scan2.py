import json, time
from playwright.sync_api import sync_playwright

C = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
B = "https://lenscabin.com/storeapp"

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=C, headless=True,
                          args=["--no-sandbox", "--disable-gpu", "--disable-dev-shm-usage", "--no-zygote"])
    ctx = b.new_context(viewport={"width": 390, "height": 844}, device_scale_factor=2)
    pg = ctx.new_page()
    errs = []
    pg.on("pageerror", lambda e: errs.append(str(e)))
    pg.goto(B + "/login.html", wait_until="load")
    pg.fill("#u", "li"); pg.fill("#p", "123123"); pg.click("#go"); pg.wait_for_timeout(2500)

    pg.goto(B + "/ship.html?v=%d" % int(time.time() * 1000), wait_until="load")
    pg.wait_for_timeout(2500)

    # 注入 2 条真实结构的扫码行（模拟订单明细生成的结果）
    pg.evaluate("""() => {
        var grp = document.querySelector('.grp');
        var hint = document.getElementById('scHint');
        var box = document.createElement('div');
        box.id = 'testSteps';
        box.innerHTML =
          '<div class="scan-step wait" id="sc1a"><span class="ic">⏳</span>' +
            '<span class="t">醋酸板材深棕方框<br><span style="font-size:11px">SKU: FR-1042 · 应发 1</span></span>' +
            '<span class="q">待扫</span></div>' +
          '<div class="scan-step wait" id="sc1b"><span class="ic">⏳</span>' +
            '<span class="t">蔡司 1.67 防蓝光<br><span style="font-size:11px">SKU: LN-2210 · 应发 1</span></span>' +
            '<span class="q">待扫</span></div>';
        grp.insertBefore(box, hint);
    }""")
    pg.wait_for_timeout(300)
    out = {}
    out["before"] = pg.evaluate("""() => ({
        steps:[...document.querySelectorAll('.scan-step')].map(e=>(e.className.match(/\\b(ok|wait)\\b/)||['?'])[0]),
        cnt:(document.getElementById('scanCnt')||{}).textContent
    })""")
    # 真实点击「一键全扫」
    pg.click(".gh .go")
    pg.wait_for_timeout(700)
    out["after"] = pg.evaluate("""() => ({
        steps:[...document.querySelectorAll('.scan-step')].map(e=>(e.className.match(/\\b(ok|wait)\\b/)||['?'])[0]),
        cnt:(document.getElementById('scanCnt')||{}).textContent,
        hint:(document.getElementById('scHint')||{}).textContent.trim().slice(0,40),
        btn:(function(g){return g?{t:g.textContent.trim(),bg:getComputedStyle(g).backgroundColor,color:getComputedStyle(g).color}:null})(document.getElementById('shipGo'))
    })""")
    pg.screenshot(path="/tmp/_nav_shots/scanall.png")
    out["pageerrors"] = errs or "(none)"
    print(json.dumps(out, ensure_ascii=False, indent=2))
    b.close()
