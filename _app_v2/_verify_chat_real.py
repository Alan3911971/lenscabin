# -*- coding: utf-8 -*-
import json, time
from playwright.sync_api import sync_playwright
CHROME = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
BASE = "https://lenscabin.com/storeapp"
with sync_playwright() as p:
    b = p.chromium.launch(executable_path=CHROME, headless=True,
        args=["--no-sandbox","--disable-gpu","--disable-dev-shm-usage","--no-zygote"])
    ctx = b.new_context(viewport={"width":390,"height":844})
    pg = ctx.new_page()
    errs=[]; pg.on("pageerror", lambda e: errs.append(str(e)))
    reqs=[]
    pg.on("request", lambda r: reqs.append(r.url) if '/merchant/api/app/ai/' in r.url else None)
    pg.goto(f"{BASE}/login.html", wait_until="load")
    pg.fill("#u","li"); pg.fill("#p","123123"); pg.click("#go"); pg.wait_for_timeout(2500)
    pg.goto(f"{BASE}/chat.html?v={int(time.time()*1000)}", wait_until="load", timeout=30000)
    pg.wait_for_timeout(2000)
    wiring = pg.evaluate("""() => ({
      pickCamera_type: typeof window.pickCamera,
      pickCamera_isReal: !!(window.pickCamera && /bindFile/.test(window.pickCamera.toString())),
      pickAlbum_isReal: !!(window.pickAlbum && /bindFile/.test(window.pickAlbum.toString())),
      paintDraft: typeof window.__paintDraft,
      stageSay: typeof window.__stageSay,
      ppCameraOnclick: (document.querySelector('.pp-item')||{}).getAttribute ? document.querySelector('.pp-item').getAttribute('onclick') : null
    })""")
    # 触发发送，观察是否真的打 /ai/text
    pg.evaluate("""() => {
      var ta=document.getElementById('ta1');
      if(ta){ ta.value='右眼 -3.00 左眼 -2.75 配黑框'; if(window.syncRight) syncRight(ta); }
      var s=document.getElementById('send1');
      if(s) s.click();
    }""")
    pg.wait_for_timeout(3500)
    print(json.dumps({"wiring":wiring, "ai_requests":reqs, "page_errors":errs or "(none)"},
                     ensure_ascii=False, indent=2))
    b.close()
