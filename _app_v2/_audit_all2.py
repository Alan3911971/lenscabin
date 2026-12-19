import json, time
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
        pg.wait_for_timeout(1700)
        info = pg.evaluate("""() => {
            var out = {dead: [], toastOnly: []};
            var names = new Set();
            document.querySelectorAll('[onclick]').forEach(function (e) {
                var s = (e.getAttribute('onclick') || '').trim();
                var m = s.match(/^([A-Za-z_$][\\w$]*)\\s*\\(/);
                if (m) names.add(m[1]);
                if (/^(AppToast|toast)\\(/.test(s)) out.toastOnly.push(s.slice(0, 55));
            });
            names.forEach(function (n) {
                if (['location','history','window','this'].indexOf(n) >= 0) return;
                if (typeof window[n] !== 'function') out.dead.push(n);
            });
            return out;
        }""")
        info["errors"] = errs[:2]
        report[name] = info

    # 只读点击测试：加工台「详情」、裂变「详情」
    click = {}
    for name, sel in [("processing", ".card .b, .card button"), ("fission", ".b")]:
        errs.clear()
        pg.goto(B + "/%s.html?v=%d" % (name, int(time.time() * 1000)), wait_until="load")
        pg.wait_for_timeout(2000)
        before = pg.evaluate("() => document.body.innerText.length")
        clicked = pg.evaluate("""(sel) => {
            var bs = [...document.querySelectorAll(sel)];
            var b = bs.find(function (x) { return /详情|查看/.test(x.textContent); }) || bs[0];
            if (!b) return null;
            var t = b.textContent.trim();
            if (/开工|完成|分配|打款|驳回|确认/.test(t)) return 'skip:' + t;
            b.click(); return t;
        }""", sel)
        pg.wait_for_timeout(1200)
        click[name] = {"btn": clicked, "after_len": pg.evaluate("() => document.body.innerText.length"),
                       "errors": errs[:2]}

    print(json.dumps({"audit": report, "clicks": click}, ensure_ascii=False, indent=2))
    b.close()
