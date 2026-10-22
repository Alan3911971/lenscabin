# -*- coding: utf-8 -*-
import json, time
from playwright.sync_api import sync_playwright
CHROME = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"
BASE = "https://lenscabin.com/storeapp"
with sync_playwright() as p:
    b = p.chromium.launch(executable_path=CHROME, headless=True,
        args=["--no-sandbox","--disable-gpu","--disable-dev-shm-usage","--no-zygote"])
    pg = b.new_context(viewport={"width":390,"height":844}).new_page()
    errs=[]; pg.on("pageerror", lambda e: errs.append(str(e)))
    pg.goto(f"{BASE}/login.html", wait_until="load")
    pg.fill("#u","li"); pg.fill("#p","123123"); pg.click("#go"); pg.wait_for_timeout(2500)
    pg.goto(f"{BASE}/chat.html?v={int(time.time()*1000)}", wait_until="load", timeout=30000)
    pg.wait_for_timeout(2000)
    out = pg.evaluate("""() => {
      const r={};
      r.voiceSupported = (typeof voiceSupported==='function') ? voiceSupported() : 'no-fn';
      r.startRec = typeof startRec; r.stopRec = typeof stopRec;
      r.pickCamera_real = !!(window.pickCamera && /bindFile/.test(window.pickCamera.toString()));
      r.paintDraft = typeof window.__paintDraft;
      // 点语音切换按钮：不支持时不应进入 voice-mode
      const row = document.querySelector('.input-row');
      const mb = document.querySelector('.mode-btn');
      if (mb) mb.click();
      r.rowVoiceModeAfterClick = row ? row.classList.contains('voice-mode') : null;
      return r;
    }""")
    print(json.dumps({"checks":out, "page_errors":errs or "(none)"}, ensure_ascii=False, indent=2))
    b.close()
