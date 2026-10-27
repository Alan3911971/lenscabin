#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
商家后台「顾客列表」姓名列取证脚本（在生产服务器本机跑，127.0.0.1 直连 8090）

用途：MEMBER-NAME-002（B 档）改前 / 改后各跑一次，产出
  <out>/customers.png    顾客列表表格截图（同一取景、同一排序）
  <out>/names.json       每行「会员」列的可见文本 + 姓名来源标记（硬证据，不靠眼看）

为什么两样一起：
  截图证明观感，JSON 证明每行到底渲染成什么。只给截图，回头看不出哪几行变了。
"""
import json
import os
import sys

from playwright.sync_api import sync_playwright

BASE = "http://127.0.0.1:8090"
USER = "sjdz"
PWD = "admin321"
CUSTOMERS = "/merchant/stores/1/customers?size=50"
CHROME = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"

out = sys.argv[1] if len(sys.argv) > 1 else "/tmp/cust"
os.makedirs(out, exist_ok=True)

READ_ROWS = r"""
() => {
  const tbl = document.querySelector('table');
  if (!tbl) return {error: 'no table', title: document.title};
  const ths = [...tbl.querySelectorAll('thead th')].map(t => (t.textContent || '').trim());
  const rows = [...tbl.querySelectorAll('tbody tr')].map(tr => {
    const tds = [...tr.querySelectorAll('td')];
    const cell = tds[1];
    let name = '', badge = '', muted = false;
    if (cell) {
      const span = cell.querySelector('span[th\\:classappend], span.fw-bold, span.text-muted');
      const anySpan = span || cell.querySelector('span');
      if (anySpan) {
        name = (anySpan.textContent || '').trim();
        muted = anySpan.classList.contains('text-muted');
      }
      const b = cell.querySelector('.badge');
      if (b) badge = (b.textContent || '').trim();
    }
    return {
      name: name,
      badge: badge,
      muted: muted,
      phone: (tds[2] ? (tds[2].textContent || '').trim() : ''),
      channel: (tds[3] ? (tds[3].textContent || '').trim() : '')
    };
  });
  const pager = document.body.innerText.match(/共\s*(\d+)\s*条/);
  return {headers: ths, rows: rows, total: pager ? pager[1] : null};
}
"""

with sync_playwright() as p:
    br = p.chromium.launch(executable_path=CHROME, args=["--no-zygote", "--no-sandbox", "--host-resolver-rules=MAP lenscabin.com 127.0.0.1"])
    ctx = br.new_context(viewport={"width": 1440, "height": 1800}, device_scale_factor=2,
                         locale="zh-CN", ignore_https_errors=True)
    pg = ctx.new_page()

    pg.goto(BASE + "/merchant/login", wait_until="domcontentloaded", timeout=45000)
    pg.fill("input[name=username]", USER)
    pg.fill("input[name=password]", PWD)
    pg.click("button[type=submit], button.btn-primary")
    # 登录会 302 到 lenscabin.com/merchant/stores/1/fullscreen（外网域名），
    # 跟跳可能超时；落不落地都不影响下一步直接 goto 顾客列表，故超时不算失败
    try:
        pg.wait_for_load_state("domcontentloaded", timeout=15000)
    except Exception:
        pass
    login_url = pg.url

    # 登录落地页可能是工作台，直接跳顾客列表
    pg.goto(BASE + CUSTOMERS, wait_until="networkidle", timeout=60000)
    data = pg.evaluate(READ_ROWS)
    data["loginUrl"] = login_url
    data["finalUrl"] = pg.url

    # 只截表格所在卡片：找包含 table 的最近容器
    el = pg.query_selector("table")
    box = el.bounding_box() if el else None
    if box:
        pad = 16
        clip = {
            "x": max(0, box["x"] - pad),
            "y": max(0, box["y"] - 56),
            "width": min(1440, box["width"] + pad * 2),
            "height": box["height"] + 96,
        }
        pg.screenshot(path=os.path.join(out, "customers.png"), clip=clip)
    else:
        pg.screenshot(path=os.path.join(out, "customers.png"), full_page=True)

    with open(os.path.join(out, "names.json"), "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)

    # 会员档案页：看姓名 + 来源小字（微信昵称 / 手机尾号）
    profiles = {}
    for mid in (15, 10):
        pg.goto("%s/merchant/stores/1/customers/%d" % (BASE, mid),
                wait_until="networkidle", timeout=60000)
        info = pg.evaluate(r"""
        () => {
          const card = document.querySelector('.col-md-4 .card');
          if (!card) return {error: 'no card'};
          const h = card.querySelector('h5');
          const sub = card.querySelector('.text-muted.small');
          return {name: h ? h.textContent.trim() : '', sub: sub ? sub.textContent.trim() : ''};
        }
        """)
        box = pg.query_selector(".col-md-4 .card")
        b = box.bounding_box() if box else None
        if b:
            pg.screenshot(path=os.path.join(out, "profile_%d.png" % mid),
                          clip={"x": max(0, b["x"] - 8), "y": max(0, b["y"] - 8),
                                "width": b["width"] + 16, "height": min(b["height"] + 16, 1000)})
        profiles[mid] = info
    with open(os.path.join(out, "profiles.json"), "w", encoding="utf-8") as f:
        json.dump(profiles, f, ensure_ascii=False, indent=2)

    br.close()

print(json.dumps({"out": out, "rows": len(data.get("rows", [])),
                  "profiles": profiles, "finalUrl": data.get("finalUrl")}, ensure_ascii=False))
