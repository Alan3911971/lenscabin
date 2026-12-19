import json, time, re
from playwright.sync_api import sync_playwright

C = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
B = "https://lenscabin.com/storeapp"
PAGES = ["todo", "chat", "order", "ship", "records", "orders",
         "processing", "refunds", "fission", "change-password", "me"]

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=C, headless=True,
                          args=["--no-sandbox", "--disable-gpu", "--disable-dev-shm-usage", "--no-zygote"])
    pg = b.new_context(viewport={"width": 390, "height": 844}).new_page()
    errs = []
    pg.on("pageerror", lambda e: errs.append(str(e)))
    pg.goto(B + "/login.html", wait_until="load")
    pg.fill("#u", "li"); pg.fill("#p", "123123"); pg.click("#go"); pg.wait_for_timeout(2500)

    report = {}
    for name in PAGES:
        errs.clear()
        pg.goto(B + "/%s.html?v=%d" % (name, int(time.time() * 1000)), wait_until="load")
        pg.wait_for_timeout(1800)
        info = pg.evaluate("""() => {
            var out = {nav: 0, dead: [], toastOnly: []};
            out.nav = document.querySelectorAll('.appnav').length
                    + (document.querySelectorAll('.tabbar').length ? 1 : 0);
            var els = [...document.querySelectorAll('[onclick]')];
            var names = new Set();
            els.forEach(function (e) {
                var s = (e.getAttribute('onclick') || '').trim();
                var m = s.match(/^([A-Za-z_$][\\w$]*)\\s*\\(/);
                if (m) names.add(m[1]);
            });
            names.forEach(function (n) {
                if (n === 'location' || n === 'history' || n === 'window' || n === 'this') return;
                if (typeof window[n] !== 'function') out.dead.push(n);
            });
            // 只弹提示、不干活的内联 onclick
            els.forEach(function (e) {
                var s = (e.getAttribute('onclick') || '').trim();
                if (/^(AppToast|toast)\\(/.test(s)) out.toastOnly.push(s.slice(0, 60));
            });
            out.title = (document.querySelector('h1') || {}).textContent || '';
            return out;
        }""")
        info["errors"] = errs[:3] or []
        report[name] = info

    print(json.dumps(report, ensure_ascii=False, indent=2))
    b.close()
