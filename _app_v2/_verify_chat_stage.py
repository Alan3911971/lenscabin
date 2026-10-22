# -*- coding: utf-8 -*-
import json, time
from playwright.sync_api import sync_playwright
CHROME = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
BASE = "https://lenscabin.com/storeapp"
JS = """() => {
  const R = el => { if(!el) return null; const b=el.getBoundingClientRect();
    return {top:Math.round(b.top),bottom:Math.round(b.bottom),h:Math.round(b.height),w:Math.round(b.width)}; };
  const st=document.querySelector('.scroll.stage');
  return {
    hasStage: !!st,
    steps: document.querySelectorAll('.stage-steps .stp').length,
    hasHead: !!document.querySelector('.stage-head'),
    hasEmpty: !!document.querySelector('.stage-empty'),
    hasCard: !!document.querySelector('.stage-result .card'),
    noDraft: st ? st.classList.contains('no-draft') : null,
    draftNo: (document.querySelector('[data-f="draftNo"]')||{}).textContent,
    name: (document.querySelector('[data-f="name"]')||{}).textContent,
    inputbar: R(document.querySelector('.input-bar')),
    appnav: R(document.querySelector('.appnav')),
    stage: R(st),
    card: R(document.querySelector('.stage-result .card')),
    docW: document.documentElement.scrollWidth, winW: window.innerWidth,
    vh: window.innerHeight
  };
}"""
with sync_playwright() as p:
    b = p.chromium.launch(executable_path=CHROME, headless=True,
        args=["--no-sandbox","--disable-gpu","--disable-dev-shm-usage","--no-zygote"])
    pg = b.new_context(viewport={"width":390,"height":844}, device_scale_factor=2).new_page()
    errs=[]; pg.on("pageerror", lambda e: errs.append(str(e)))
    cons=[]; pg.on("console", lambda m: cons.append(m.text) if m.type=="error" else None)
    pg.goto(f"{BASE}/login.html", wait_until="load")
    pg.fill("#u","li"); pg.fill("#p","123123"); pg.click("#go"); pg.wait_for_timeout(2500)
    pg.goto(f"{BASE}/chat.html?v={int(time.time()*1000)}", wait_until="load", timeout=30000)
    pg.wait_for_timeout(2500)
    print(json.dumps(pg.evaluate(JS), ensure_ascii=False, indent=2))
    print("PAGE ERRORS:", errs or "(none)")
    print("CONSOLE ERRORS:", cons or "(none)")
    pg.screenshot(path="/tmp/_nav_shots/chat_stage.png", full_page=False)
    b.close()
