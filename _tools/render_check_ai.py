import json, sys, time
from playwright.sync_api import sync_playwright

SCREENS = ["agenttask", "monitor", "aimember", "ai", "airoster", "wxagent"]
URL = "https://lenscabin.com/storeapp/ai.html"

console_errors = []
page_errors = []
bad_requests = []
report = {}

with sync_playwright() as p:
    b = p.chromium.launch(headless=True, args=["--no-zygote", "--no-sandbox"])
    ctx = b.new_context(viewport={"width": 390, "height": 844},
                        user_agent="Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148")
    pg = ctx.new_page()
    pg.on("console", lambda m: console_errors.append(m.text) if m.type == "error" else None)
    pg.on("pageerror", lambda e: page_errors.append(str(e)))
    def on_resp(r):
        if r.status >= 400:
            bad_requests.append("%s %s" % (r.status, r.url.split("?")[0]))
    pg.on("response", on_resp)

    pg.goto(URL, wait_until="load", timeout=45000)
    pg.wait_for_timeout(2500)

    # 页面基础结构
    base = pg.evaluate("""() => ({
        hasScreens: !!document.querySelector('.scr'),
        scrCount: document.querySelectorAll('.scr').length,
        booted: typeof window.APICore !== 'undefined' || !!document.getElementById('s-all'),
        title: document.title
    })""")
    report["base"] = base

    for sid in SCREENS:
        before = len(page_errors)
        pg.evaluate("""(sid) => {
            document.dispatchEvent(new CustomEvent('screen:enter', {detail:{id:sid, params:{}}}));
        }""", sid)
        pg.wait_for_timeout(1600)
        info = pg.evaluate("""(sid) => {
            var e = document.getElementById('s-' + sid);
            if (!e) return {exists:false};
            var r = e.getBoundingClientRect();
            var txt = (e.innerText || '').replace(/\\s+/g,' ').trim().slice(0,160);
            var grps = [].slice.call(e.querySelectorAll('.grp')).map(function(g){
                return {id:g.id||'', shown: g.style.display !== 'none'};
            });
            return {exists:true, on:e.classList.contains('on'), w:Math.round(r.width), h:Math.round(r.height),
                    hasWip: !!e.querySelector('.scr-wip'), text:txt, grps:grps};
        }""", sid)
        info["newPageErrors"] = page_errors[before:]
        report[sid] = info

    pg.screenshot(path="/tmp/render_ai.png", full_page=False)
    b.close()

report["console_errors"] = console_errors
report["page_errors"] = page_errors
report["bad_requests"] = sorted(set(bad_requests))
print(json.dumps(report, ensure_ascii=False, indent=1))
