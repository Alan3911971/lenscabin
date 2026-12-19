import json, time
from playwright.sync_api import sync_playwright

C = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
B = "https://lenscabin.com/storeapp"
PAGES = ["todo", "chat", "order", "ship", "records", "orders",
         "processing", "refunds", "fission", "change-password", "me"]
SELECTOR = "[onclick],button,.nav-manual,.seg-btn,.chip,.tab,.rowitem,.b"

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=C, headless=True,
                          args=["--no-sandbox", "--disable-gpu", "--disable-dev-shm-usage", "--no-zygote"])
    pg = b.new_context(viewport={"width": 390, "height": 844}).new_page()
    errs = []
    pg.on("pageerror", lambda e: errs.append(str(e)[:160]))
    pg.goto(B + "/login.html", wait_until="load")
    pg.fill("#u", "li"); pg.fill("#p", "123123"); pg.click("#go"); pg.wait_for_timeout(2500)

    report = {}
    for name in PAGES:
        pg.goto(B + "/%s.html?v=%d" % (name, int(time.time() * 1000)), wait_until="load")
        pg.wait_for_timeout(2000)
        n = pg.evaluate("""(sel) => [...document.querySelectorAll(sel)].filter(function (e) {
            var r = e.getBoundingClientRect(); var cs = getComputedStyle(e);
            return r.width >= 4 && r.height >= 4 && cs.display !== 'none' && cs.visibility !== 'hidden';
        }).length""", SELECTOR)
        bad = {}
        for i in range(n):
            errs.clear()
            pg.goto(B + "/%s.html?v=%d" % (name, int(time.time() * 1000)), wait_until="load")
            pg.wait_for_timeout(1400)
            pg.evaluate("""(a) => {
                var sel = a[0], i = a[1];
                var vis = [...document.querySelectorAll(sel)].filter(function (e) {
                    var r = e.getBoundingClientRect(); var cs = getComputedStyle(e);
                    return r.width >= 4 && r.height >= 4 && cs.display !== 'none' && cs.visibility !== 'hidden';
                });
                var e = vis[i]; if (e) e.click();
            }""", [SELECTOR, i])
            pg.wait_for_timeout(800)
            if errs:
                label = pg.evaluate("""(a) => {
                    var sel = a[0], i = a[1];
                    var vis = [...document.querySelectorAll(sel)].filter(function (e) {
                        var r = e.getBoundingClientRect(); var cs = getComputedStyle(e);
                        return r.width >= 4 && r.height >= 4 && cs.display !== 'none' && cs.visibility !== 'hidden';
                    });
                    var e = vis[i]; return e ? ((e.textContent || '').replace(/\\s+/g, ' ').trim().slice(0, 14) + ' | ' + (e.getAttribute('onclick') || '').slice(0, 30)) : '?';
                }""", [SELECTOR, i])
                bad[label] = errs[0]
            pg.evaluate("""() => {var a = document.getElementById('_apCancel'); if (a) a.click();
                                 var c = document.getElementById('_acNo'); if (c) c.click();}""")
        report[name] = {"clickables": n, "errors": bad}

    print(json.dumps(report, ensure_ascii=False, indent=2))
    b.close()
