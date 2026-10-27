#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
门店自助充值入口取证（8089，本次上线的入口）
- /admin/store/quota            额度总览（试戴次数池 + 模型 token 池 + 购买记录）
- /admin/store/quota/purchase   购买页（配额类型切换 → 单价 × 数量实时预览）
只截图不点「立即购买」，避免产生真实微信预下单记录。
"""
import json
import os
import sys

from playwright.sync_api import sync_playwright

BASE = "http://sj.lenscabin.com:8089"
USER = "sjdz"
PWD = "admin321"
CHROME = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"

out = sys.argv[1] if len(sys.argv) > 1 else "/tmp/quota"
os.makedirs(out, exist_ok=True)

READ = r"""
() => {
  const txt = (document.body.innerText || '').replace(/\n{2,}/g, '\n');
  const opts = [...document.querySelectorAll('select option')].map(o => o.textContent.trim());
  const price = [...document.querySelectorAll('[id*=price],[class*=price],.text-danger,.fw-bold')]
        .map(e => (e.textContent || '').trim()).filter(t => t && t.length < 60).slice(0, 12);
  return {path: location.pathname, title: document.title,
          snippet: txt.slice(0, 600), options: opts, priceTexts: price};
}
"""

with sync_playwright() as p:
    br = p.chromium.launch(executable_path=CHROME,
                           args=["--no-zygote", "--no-sandbox",
                                 "--host-resolver-rules=MAP sj.lenscabin.com 127.0.0.1"])
    ctx = br.new_context(viewport={"width": 1440, "height": 1400}, device_scale_factor=2,
                         locale="zh-CN", ignore_https_errors=True)
    pg = ctx.new_page()
    pg.goto(BASE + "/admin/login", wait_until="domcontentloaded", timeout=45000)
    pg.fill("input[name=username]", USER)
    pg.fill("input[name=password]", PWD)
    pg.click("button[type=submit], button.btn-primary")
    try:
        pg.wait_for_load_state("domcontentloaded", timeout=15000)
    except Exception:
        pass

    result = {}
    for key, path in (("quota", "/admin/store/quota"),
                      ("purchase", "/admin/store/quota/purchase")):
        pg.goto(BASE + path, wait_until="networkidle", timeout=60000)
        result[key] = pg.evaluate(READ)
        pg.screenshot(path=os.path.join(out, "%s.png" % key), full_page=True)

    with open(os.path.join(out, "quota.json"), "w", encoding="utf-8") as f:
        json.dump(result, f, ensure_ascii=False, indent=2)
    br.close()

print(json.dumps({"out": out,
                  "quota_path": result["quota"]["path"],
                  "purchase_path": result["purchase"]["path"],
                  "purchase_options": result["purchase"]["options"]}, ensure_ascii=False))
