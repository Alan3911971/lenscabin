import json, time
from playwright.sync_api import sync_playwright

C = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
B = "https://lenscabin.com/storeapp"

WANT = {
    "chat": ["askFix", "confirmDraft", "onSend"],
    "records": ["claimDlg", "findOrdersOf", "openOrder", "openOrderFor"],
    "orders": ["load"],
    "processing": ["advance", "assignDlg", "openDetail"],
    "fission": ["doDetail", "doPay", "doReject", "load"],
    "order": ["delIt", "doMemberSearch", "mkProd", "submit1"],
}

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=C, headless=True,
                          args=["--no-sandbox", "--disable-gpu", "--disable-dev-shm-usage", "--no-zygote"])
    pg = b.new_context(viewport={"width": 390, "height": 844}).new_page()
    pg.goto(B + "/login.html", wait_until="load")
    pg.fill("#u", "li"); pg.fill("#p", "123123"); pg.click("#go"); pg.wait_for_timeout(2500)

    report = {}
    for name, names in WANT.items():
        pg.goto(B + "/%s.html?v=%d" % (name, int(time.time() * 1000)), wait_until="load")
        pg.wait_for_timeout(1800)
        info = pg.evaluate("""(names) => names.map(function (n) {
            var f = window[n];
            if (typeof f !== 'function') return {n: n, type: typeof f};
            var s = '';
            try { s = f.toString(); } catch (e) { s = '?'; }
            return {n: n, type: 'function', len: s.length,
                    api: s.indexOf('AppApi.') >= 0,
                    go: s.indexOf('AppGo(') >= 0,
                    head: s.replace(/\\s+/g, ' ').slice(0, 70)};
        })""", names)
        report[name] = info
    print(json.dumps(report, ensure_ascii=False, indent=2))
    b.close()
