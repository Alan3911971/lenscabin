import json, time, re
from playwright.sync_api import sync_playwright

C = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
B = "https://lenscabin.com/storeapp"

PAGES = ["todo", "chat", "order", "ship", "records", "orders",
         "processing", "refunds", "fission", "change-password", "me"]

# 会真的写数据的按钮：只验证「点了会弹确认/校验」，绝不点二次确认
DANGER = re.compile(r"打款|驳回|确认退款|确认开单|提交|发货|开工|完成|质检|交付|删除|移除|认领|分配|建档|保存|修改密码|退出")


def collect(pg):
    return pg.evaluate("""() => {
        var out = [];
        var els = [...document.querySelectorAll('[onclick],button,.nav-manual,.seg-btn,.chip,.tab,.rowitem,.b')];
        for (var i = 0; i < els.length; i++) {
            var e = els[i];
            var r = e.getBoundingClientRect();
            if (r.width < 4 || r.height < 4) continue;      // 不可见的不点
            var cs = getComputedStyle(e);
            if (cs.display === 'none' || cs.visibility === 'hidden' || cs.opacity === '0') continue;
            var txt = (e.textContent || '').replace(/\\s+/g, ' ').trim().slice(0, 18);
            var oc = e.getAttribute('onclick') || '';
            out.push({i: out.length, txt: txt, oc: oc.slice(0, 40), tag: e.tagName});
        }
        return out;
    }""")


def snapshot(pg):
    return pg.evaluate("""() => ({
        url: location.href.split('/storeapp/')[1] || location.href,
        bodyLen: document.body.innerText.length,
        overlay: !!document.getElementById('_appPrompt') || !!document.getElementById('_appConfirm'),
        sheet: !!document.querySelector('.sheet.on, .sheet.show, .sheet[style*="display: block"]'),
        toast: (function () {
            var t = document.querySelector('.mini-toast, .toast, .appToast');
            return t && getComputedStyle(t).display !== 'none' ? t.textContent.trim().slice(0, 40) : null;
        })()
    })""")


with sync_playwright() as p:
    b = p.chromium.launch(executable_path=C, headless=True,
                          args=["--no-sandbox", "--disable-gpu", "--disable-dev-shm-usage", "--no-zygote"])
    ctx = b.new_context(viewport={"width": 390, "height": 844})
    pg = ctx.new_page()
    errs, reqs = [], []
    pg.on("pageerror", lambda e: errs.append(str(e)))
    pg.on("request", lambda r: reqs.append((r.method, r.url)) if "/merchant/api/app/" in r.url else None)

    pg.goto(B + "/login.html", wait_until="load")
    pg.fill("#u", "li"); pg.fill("#p", "123123"); pg.click("#go"); pg.wait_for_timeout(2500)

    report = {}
    for name in PAGES:
        page_bugs = []
        # 先取一次元素清单
        pg.goto(B + "/%s.html?v=%d" % (name, int(time.time() * 1000)), wait_until="load")
        pg.wait_for_timeout(2200)
        items = collect(pg)
        for it in items:
            errs.clear(); reqs.clear()
            pg.goto(B + "/%s.html?v=%d" % (name, int(time.time() * 1000)), wait_until="load")
            pg.wait_for_timeout(1800)
            before = snapshot(pg)
            clicked = pg.evaluate("""(i) => {
                var els = [...document.querySelectorAll('[onclick],button,.nav-manual,.seg-btn,.chip,.tab,.rowitem,.b')];
                var vis = els.filter(function (e) { var r = e.getBoundingClientRect(); return r.width >= 4 && r.height >= 4; });
                var e = vis[i]; if (!e) return false; e.click(); return true;
            }""", it["i"])
            pg.wait_for_timeout(1100)
            after = snapshot(pg)
            # 关掉可能弹出的弹层（不确认写操作）
            pg.evaluate("""() => {
                var a = document.getElementById('_apCancel'); if (a) a.click();
                var c = document.getElementById('_acNo'); if (c) c.click();
            }""")
            pg.wait_for_timeout(200)

            wrote = [r for r in reqs if r[0] in ("POST", "PUT", "DELETE")]
            api = [r for r in reqs if "/ai/" not in r[1]]
            effect = (after["url"] != before["url"] or after["overlay"] or after["sheet"]
                      or after["toast"] or abs(after["bodyLen"] - before["bodyLen"]) > 15 or api)

            danger = bool(DANGER.search(it["txt"]) or re.search(r"doPay|doReject|confirm|advance|ship|claim|assign|submit|logout", it["oc"]))
            if errs:
                page_bugs.append({"txt": it["txt"], "oc": it["oc"], "kind": "JS报错", "err": errs[:2]})
            elif not clicked:
                page_bugs.append({"txt": it["txt"], "oc": it["oc"], "kind": "点不到"})
            elif not effect and not danger:
                page_bugs.append({"txt": it["txt"], "oc": it["oc"], "kind": "点了没任何反应"})

        report[name] = {"clickables": len(items), "bugs": page_bugs}

    print(json.dumps(report, ensure_ascii=False, indent=2))
    b.close()
