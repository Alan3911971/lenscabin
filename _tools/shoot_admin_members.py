#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
SaaS 后台（8089）「会员列表 / 会员详情」姓名取证脚本（在生产服务器本机跑）

用途：MEMBER-NAME-003 部署后验证 admin 侧也走四级降级，不再显示空白 / LensCabin会员XXXX。
入口说明：8089 的 login 按 Host 头分支，打 127.0.0.1 会走非 saas 分支（门店 staff 认证），
         所以用门店账号 sjdz/admin321 登录，能进 /admin/store/members。
产出：<out>/admin_members.png、<out>/admin_member_detail.png、<out>/admin_names.json
"""
import json
import os
import sys

from playwright.sync_api import sync_playwright

BASE = "http://sj.lenscabin.com:8089"
USER = "sjdz"
PWD = "admin321"
CHROME = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"

out = sys.argv[1] if len(sys.argv) > 1 else "/tmp/adm"
os.makedirs(out, exist_ok=True)

READ_ROWS = r"""
() => {
  const tbl = document.querySelector('table');
  if (!tbl) {
    return {error: 'no table', title: document.title,
            snip: (document.body.innerText || '').slice(0, 300)};
  }
  const ths = [...tbl.querySelectorAll('thead th')].map(t => (t.textContent || '').trim());
  const rows = [...tbl.querySelectorAll('tbody tr')].map(tr => {
    const tds = [...tr.querySelectorAll('td')];
    const cell = tds[0];
    let name = '', subs = [];
    if (cell) {
      const strong = cell.querySelector('.fw-semibold');
      name = strong ? strong.textContent.trim() : '';
      subs = [...cell.querySelectorAll('.small.text-muted')].map(s => (s.textContent || '').trim());
    }
    return {name: name, subs: subs,
            phone: (tds[1] ? (tds[1].textContent || '').trim() : '')};
  });
  return {headers: ths, rows: rows, loginUrl: location.href};
}
"""

with sync_playwright() as p:
    br = p.chromium.launch(executable_path=CHROME, args=["--no-zygote", "--no-sandbox", "--host-resolver-rules=MAP sj.lenscabin.com 127.0.0.1"])
    ctx = br.new_context(viewport={"width": 1440, "height": 1600}, device_scale_factor=2,
                         locale="zh-CN")
    pg = ctx.new_page()

    pg.goto(BASE + "/admin/login", wait_until="domcontentloaded", timeout=45000)
    pg.fill("input[name=username]", USER)
    pg.fill("input[name=password]", PWD)
    pg.click("button[type=submit], button.btn-primary")
    pg.wait_for_load_state("domcontentloaded", timeout=45000)
    login_url = pg.url

    pg.goto(BASE + "/admin/store/members", wait_until="networkidle", timeout=60000)
    data = pg.evaluate(READ_ROWS)
    data["afterLoginUrl"] = pg.url

    el = pg.query_selector("table")
    box = el.bounding_box() if el else None
    if box:
        pad = 16
        pg.screenshot(path=os.path.join(out, "admin_members.png"),
                      clip={"x": max(0, box["x"] - pad), "y": max(0, box["y"] - 56),
                            "width": min(1440, box["width"] + pad * 2),
                            "height": min(1800, box["height"] + 96)})
    else:
        pg.screenshot(path=os.path.join(out, "admin_members.png"), full_page=True)

    # 详情页：取列表里第一条有 id 的（从 DOM 链接里抠）
    detail = {}
    link = pg.query_selector("tbody tr td a[href*='/admin/store/members/']")
    if link:
        href = link.get_attribute("href")
        pg.goto(BASE + href, wait_until="networkidle", timeout=60000)
        detail = pg.evaluate(r"""
        () => {
          const card = document.querySelector('.card .card-body');
          const h = document.querySelector('.card h5');
          const badges = [...document.querySelectorAll('.card .badge')]
                .map(b => (b.textContent || '').trim()).slice(0, 8);
          return {href: location.pathname, name: h ? h.textContent.trim() : '',
                  badges: badges, hasCard: !!card};
        }
        """)
        el2 = pg.query_selector(".card")
        b2 = el2.bounding_box() if el2 else None
        if b2:
            pg.screenshot(path=os.path.join(out, "admin_member_detail.png"),
                          clip={"x": max(0, b2["x"] - 8), "y": max(0, b2["y"] - 8),
                                "width": min(1000, b2["width"] + 16),
                                "height": min(700, b2["height"] + 16)})

    data["detail"] = detail
    data["loginUrl"] = login_url
    with open(os.path.join(out, "admin_names.json"), "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)

    br.close()

print(json.dumps({"out": out, "rows": len(data.get("rows", [])),
                  "detail": detail.get("name"), "err": data.get("error")},
                 ensure_ascii=False))
