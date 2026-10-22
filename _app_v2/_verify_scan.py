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

    ids = pg.evaluate("""async () => {
        var r = await AppApi.orders({ size: 12 });
        return (r.list||[]).map(o => ({id:o.id, st:o.status}));
    }""")
    print("orders:", json.dumps(ids, ensure_ascii=False))

    results = []
    for o in ids[:6]:
        pg.goto(B + "/ship.html?id=%s&v=%d" % (o["id"], int(time.time() * 1000)), wait_until="load")
        pg.wait_for_timeout(2200)
        info = pg.evaluate("""() => {
            var steps=[...document.querySelectorAll('.scan-step')];
            var cnt=document.getElementById('scanCnt');
            var go=document.querySelector('.gh .go');
            return {n:steps.length,
                    cls:steps.map(e=>(e.className.match(/\\b(ok|wait|no)\\b/)||['?'])[0]),
                    cnt:cnt?cnt.textContent:null,
                    goOnclick:go?go.getAttribute('onclick'):null};
        }""")
        info["id"] = o["id"]; info["st"] = o["st"]
        if info["n"]:
            pg.evaluate("() => window.scanAll()")
            pg.wait_for_timeout(500)
            info["after"] = pg.evaluate("""() => {
                var steps=[...document.querySelectorAll('.scan-step')];
                var cnt=document.getElementById('scanCnt');
                var g=document.getElementById('shipGo');
                return {cls:steps.map(e=>(e.className.match(/\\b(ok|wait|no)\\b/)||['?'])[0]),
                        cnt:cnt?cnt.textContent:null,
                        btn:g?{t:g.textContent.trim(),bg:getComputedStyle(g).backgroundColor,color:getComputedStyle(g).color}:null};
            }""")
        results.append(info)
    print(json.dumps(results, ensure_ascii=False, indent=2))
    print("pageerrors:", errs or "(none)")
    b.close()
