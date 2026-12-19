# -*- coding: utf-8 -*-
"""v4 渲染核验：登录后逐页读取计算样式 + 捕获 JS 报错。"""
import json, sys
from playwright.sync_api import sync_playwright

CHROME = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
BASE = "https://lenscabin.com/storeapp"
PAGES = ["order.html", "ship.html", "records.html", "chat.html"]
OUT = "/tmp/_v4_shots"

def gcs(page, sel, props):
    return page.evaluate(
        """(args) => {
            const el = document.querySelector(args.sel);
            if (!el) return {missing:true};
            const cs = getComputedStyle(el);
            const r = {};
            for (const p of args.props) r[p] = cs.getPropertyValue(p);
            return r;
        }""", {"sel": sel, "props": props})

def main():
    import os
    os.makedirs(OUT, exist_ok=True)
    result = {}
    console_errs = []
    page_errs = []
    with sync_playwright() as p:
        browser = p.chromium.launch(
            executable_path=CHROME, headless=True,
            args=["--no-sandbox","--disable-gpu","--disable-dev-shm-usage","--no-zygote"])
        ctx = browser.new_context(viewport={"width":390,"height":844},
                                  device_scale_factor=2)
        page = ctx.new_page()
        page.on("console", lambda m: console_errs.append(m.text) if m.type=="error" else None)
        page.on("pageerror", lambda e: page_errs.append(str(e)))

        # 登录
        page.goto(f"{BASE}/login.html", wait_until="load", timeout=30000)
        page.fill("#u", "li")
        page.fill("#p", "123123")
        page.click("#go")
        page.wait_for_timeout(2500)

        for pg in PAGES:
            url = f"{BASE}/{pg}"
            try:
                page.goto(url, wait_until="load", timeout=30000)
            except Exception as e:
                result[pg] = {"goto_error": str(e)}
                continue
            page.wait_for_timeout(2500)  # 等 JS 跑完（含接口回填）
            rec = {}
            rec["body"] = gcs(page, "body", ["background-color"])
            rec["topbar_h1"] = gcs(page, ".topbar h1, .navbar .title", ["font-size","font-weight"])
            if pg == "order.html":
                rec["abar_go"] = gcs(page, ".man .abar .go", ["background-color","color"])
                rec["seg_on"] = gcs(page, ".seg .seg-btn.on", ["color"])
            if pg == "ship.html":
                rec["shipGo"] = gcs(page, "#shipGo", ["background-color","color"])
                # 模拟就绪：填单号 + 标记已扫，再读（验证品牌蓝）
                page.evaluate("""()=>{
                    const no=document.getElementById('exno1'); if(no) no.value='SF123';
                    const b=document.getElementById('sc1b'); if(b){b.className='scan-step ok';}
                    if(typeof chkShip==='function') chkShip(1);
                }""")
                page.wait_for_timeout(300)
                rec["shipGo_ready"] = gcs(page, "#shipGo", ["background-color","color"])
            if pg == "records.html":
                rec["tt"] = gcs(page, ".topbar .tt", ["border-radius","background-color","width","height"])
                rec["dstat_v"] = gcs(page, ".dstat .d .v", ["color"])
                rec["rc_ph"] = gcs(page, ".rc .ph", ["background-color"])
            if pg == "chat.html":
                rec["navbar"] = gcs(page, ".navbar", ["background-color","backdrop-filter"])
                rec["nav_manual"] = gcs(page, ".nav-manual", ["background-color","color"])
                rec["bubble"] = gcs(page, ".bubble", ["background-color"])
            try:
                page.screenshot(path=f"{OUT}/{pg.replace('.html','')}.png", full_page=False)
            except Exception as e:
                rec["shot_error"] = str(e)
            result[pg] = rec

        browser.close()

    print(json.dumps(result, ensure_ascii=False, indent=2))
    print("=== CONSOLE ERRORS ===")
    print("\n".join(console_errs) or "(none)")
    print("=== PAGE ERRORS ===")
    print("\n".join(page_errs) or "(none)")

if __name__ == "__main__":
    main()
