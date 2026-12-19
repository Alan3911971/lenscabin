import json, time
from playwright.sync_api import sync_playwright

C = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
B = "https://lenscabin.com/storeapp"

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=C, headless=True,
                          args=["--no-sandbox", "--disable-gpu", "--disable-dev-shm-usage", "--no-zygote"])
    pg = b.new_context(viewport={"width": 390, "height": 844}).new_page()
    errs = []
    reqs = []
    pg.on("pageerror", lambda e: errs.append(str(e)))
    pg.on("request", lambda r: reqs.append(r.url) if "/merchant/api/app/" in r.url else None)
    pg.goto(B + "/login.html", wait_until="load")
    pg.fill("#u", "li"); pg.fill("#p", "123123"); pg.click("#go"); pg.wait_for_timeout(2500)

    out = {}

    # orders：点刷新按钮（onclick load()）
    pg.goto(B + "/orders.html?v=%d" % int(time.time() * 1000), wait_until="load")
    pg.wait_for_timeout(1800)
    reqs.clear(); errs.clear()
    clicked = pg.evaluate("""() => {
        var b = [...document.querySelectorAll('[onclick]')].find(function (e) {
            return /load\\(\\)/.test(e.getAttribute('onclick') || ''); });
        if (!b) return null; b.click(); return b.textContent.trim().slice(0, 20);
    }""")
    pg.wait_for_timeout(1800)
    out["orders_refresh"] = {"btn": clicked,
                             "req": [u.split('/app/')[-1].split('?')[0] for u in reqs],
                             "errors": errs[:2]}

    # processing：openDetail 真实调用
    pg.goto(B + "/processing.html?v=%d" % int(time.time() * 1000), wait_until="load")
    pg.wait_for_timeout(2200)
    errs.clear()
    out["proc_type"] = pg.evaluate("() => typeof window.openDetail")
    pid = pg.evaluate("""async () => { var r = await AppApi.processing({status:'PROCESSING', size:1});
        return (r.list && r.list[0]) ? r.list[0].id : null; }""")
    if pid:
        pg.evaluate("(id) => window.openDetail(id)", pid)
        pg.wait_for_timeout(1200)
    out["proc_detail"] = {"id": pid, "errors": errs[:2]}

    # fission：doDetail 真实调用
    pg.goto(B + "/fission.html?v=%d" % int(time.time() * 1000), wait_until="load")
    pg.wait_for_timeout(2000)
    errs.clear()
    out["fis_types"] = pg.evaluate("() => [typeof doPay, typeof doReject, typeof doDetail, typeof load]")
    wid = pg.evaluate("""async () => { var r = await AppApi.fissionWithdraws({status:'PENDING'});
        return (r.list && r.list[0]) ? r.list[0].id : null; }""")
    if wid:
        pg.evaluate("(id) => window.doDetail(id)", wid)
        pg.wait_for_timeout(1500)
    out["fis_detail"] = {"id": wid, "errors": errs[:2]}

    # chat / records 关键处理器类型
    pg.goto(B + "/chat.html?v=%d" % int(time.time() * 1000), wait_until="load")
    pg.wait_for_timeout(1800)
    out["chat_types"] = pg.evaluate("() => [typeof window.confirmDraft, typeof window.askFix]")
    pg.goto(B + "/records.html?v=%d" % int(time.time() * 1000), wait_until="load")
    pg.wait_for_timeout(1800)
    out["rec_types"] = pg.evaluate("() => [typeof claimDlg, typeof openOrder, typeof openOrderFor, typeof findOrdersOf]")
    out["final_errors"] = errs[:3] or "(none)"

    print(json.dumps(out, ensure_ascii=False, indent=2))
    b.close()
