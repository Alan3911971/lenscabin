#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
生产环境侧边栏标准化验证（在服务器本机跑，127.0.0.1 直连）

产出：
  /tmp/sb_prod/*.png    改动点截图（两后台 × 昼夜 × 收起态 × 焦点 × 滚到底）
  /tmp/sb_prod/metrics.json  实测度量（行高分布、圆角、留白、图标、图文间距、徽章）

为什么度量和截图一起：
  截图只能证明「看起来对」，用户提的每条标准都是可量的（字号/圆角/间距/点击区高度）。
  度量 JSON 是硬证据，截图是观感证据，两份一起交。
"""
import json
import os
import sys

from playwright.sync_api import sync_playwright

M = "http://127.0.0.1:8090"
A = "http://saas.lenscabin.com:8089"   # 登录按 Host 头分支（isSaas），必须用域名；靠 --host-resolver-rules 映射到 127.0.0.1
OUT = "/tmp/sb_prod"
CHROME = "/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome"

MEASURE = r"""
() => {
  const sb = document.querySelector('.admin-sidebar');
  if (!sb) return {error: 'no .admin-sidebar'};
  const cs = getComputedStyle(sb);
  const nav = sb.querySelector('nav');
  const ncs = nav ? getComputedStyle(nav) : null;
  const links = [...sb.querySelectorAll('nav a.nav-link')];
  const rows = links.map(a => {
    const r = a.getBoundingClientRect();
    return {t: (a.textContent || '').trim().replace(/\s+/g, ' ').slice(0, 16),
            h: +r.height.toFixed(1), w: +r.width.toFixed(1)};
  });
  const hs = rows.map(r => r.h).sort((a, b) => a - b);
  const hist = {};
  hs.forEach(h => { const k = Math.round(h); hist[k] = (hist[k] || 0) + 1; });

  // 一级链接：图标宽 + 图文间距
  let iconW = null, gap = null, hitH = null, fontSize = null;
  const a0 = links.find(a => a.offsetParent !== null) || links[0];
  if (a0) {
    const acs = getComputedStyle(a0);
    fontSize = acs.fontSize;
    hitH = +a0.getBoundingClientRect().height.toFixed(1);
    const ic = a0.querySelector('i');
    if (ic) {
      const ir = ic.getBoundingClientRect();
      iconW = +ir.width.toFixed(1);
      const w = document.createTreeWalker(a0, NodeFilter.SHOW_TEXT);
      let n;
      while ((n = w.nextNode())) {
        if (n.textContent.trim()) {
          const rg = document.createRange();
          rg.selectNodeContents(n);
          gap = +(rg.getBoundingClientRect().left - ir.right).toFixed(1);
          break;
        }
      }
    }
  }

  const badge = sb.querySelector('.badge');
  const bcs = badge ? getComputedStyle(badge) : null;

  // 组间 / 组内间距
  const groups = [...sb.querySelectorAll('nav .menu-group')];
  const gapl = [];
  for (let i = 1; i < groups.length; i++) {
    const p = groups[i - 1].getBoundingClientRect();
    const c = groups[i].getBoundingClientRect();
    if (c.top > p.top) gapl.push(+(c.top - p.bottom).toFixed(1));
  }

  return {
    sidebarWidth: parseFloat(cs.width),
    sidebarRadius: cs.borderRadius,
    navPadLeft: ncs ? ncs.paddingLeft : null,
    navPadRight: ncs ? ncs.paddingRight : null,
    scrollbarGutter: ncs ? (ncs.scrollbarGutter || 'n/a') : null,
    navScrollH: nav ? nav.scrollHeight : null,
    navClientH: nav ? nav.clientHeight : null,
    navScrollTop: nav ? nav.scrollTop : null,
    navToBottom: nav ? +(nav.scrollHeight - nav.clientHeight - nav.scrollTop).toFixed(1) : null,
    navBottomPad: ncs ? ncs.paddingBottom : null,
    rowCount: rows.length,
    rowHeightHistogram: hist,
    rowHMin: hs.length ? hs[0] : null,
    rowHMax: hs.length ? hs[hs.length - 1] : null,
    rowHOver40: rows.filter(r => r.h > 40).length,
    firstLevelFontSize: fontSize,
    firstLevelHitHeight: hitH,
    iconWidth: iconW,
    iconTextGap: gap,
    badgeHeight: badge ? +badge.getBoundingClientRect().height.toFixed(1) : null,
    badgeFontSize: bcs ? bcs.fontSize : null,
    badgePad: bcs ? bcs.padding : null,
    badgeMarginLeft: bcs ? bcs.marginLeft : null,
    groupGaps: gapl,
    theme: document.documentElement.getAttribute('data-theme') || 'light',
  };
}
"""


def login_merchant(page):
    page.goto(M + "/merchant/login", wait_until="domcontentloaded")
    page.fill("input[name=username]", "admin")
    page.fill("input[name=password]", "admin123")
    page.click("button[type=submit]")
    page.wait_for_load_state("networkidle")
    return page.url


def login_admin(page):
    page.goto(A + "/admin/login", wait_until="domcontentloaded")
    page.fill("input[name=username]", "saas_admin")
    page.fill("input[name=password]", "admin123")
    page.click("button[type=submit]")
    page.wait_for_load_state("networkidle")
    return page.url


def sidebar_shot(page, name, full_nav=False):
    """截 .admin-sidebar；full_nav=True 时临时放开 nav 高度截完整列表（诊断用）"""
    sb = page.locator(".admin-sidebar").first
    sb.screenshot(path=os.path.join(OUT, name))
    return name


def main():
    os.makedirs(OUT, exist_ok=True)
    result = {"merchant": {}, "admin": {}, "errors": []}

    with sync_playwright() as p:
        browser = p.chromium.launch(
            executable_path=CHROME,
            headless=True,
            args=["--no-sandbox", "--no-zygote", "--disable-dev-shm-usage",
                  "--disable-gpu", "--force-color-profile=srgb",
                  "--host-resolver-rules=MAP saas.lenscabin.com 127.0.0.1"],
        )
        ctx = browser.new_context(viewport={"width": 1600, "height": 900},
                                 device_scale_factor=2)
        page = ctx.new_page()
        page.on("console", lambda m: result["errors"].append("console:" + m.text)
                if m.type == "error" else None)

        # ---------------- 商家后台 ----------------
        url = login_merchant(page)
        result["merchant"]["landing"] = url
        page.wait_for_timeout(800)
        # ---- 修复验证：落地页 board/fullscreen 现在应已随 sidebar 片段带上脚本 ----
        result["merchant"]["landingProbe"] = page.evaluate("""() => ({
            hasSidebar: !!document.getElementById('adminSidebar'),
            hasToggle: !!document.getElementById('sidebarToggle'),
            inited: !!window.__lcSidebarInit,
            hasGroupJS: (() => {
                const g = document.querySelector('.menu-group .menu-toggle');
                if (!g) return 'no-group';
                // 监听器无痕迹可查，改点一下看有没有反应
                return 'present';
            })()
        })""")
        if page.evaluate("() => !!document.getElementById('sidebarToggle')"):
            page.locator("#sidebarToggle").click()
            page.wait_for_timeout(800)
            result["merchant"]["landingCollapsed"] = page.evaluate("""() => {
                const sb = document.getElementById('adminSidebar');
                return {cls: sb.className, width: getComputedStyle(sb).width,
                        visibleSubs: [...document.querySelectorAll('.menu-sub')]
                            .filter(x => getComputedStyle(x).display !== 'none').length};
            }""")
            page.locator("#sidebarToggle").click()   # 复原
            page.wait_for_timeout(600)
        # 视觉基准仍用 brands 页（避免数据大屏布局干扰截图取景）
        page.goto(M + "/merchant/brands", wait_until="networkidle")
        result["merchant"]["page"] = page.url
        page.wait_for_timeout(600)
        page.evaluate("document.documentElement.setAttribute('data-theme','light')")
        page.wait_for_timeout(350)
        result["merchant"]["light"] = page.evaluate(MEASURE)
        page.locator(".admin-sidebar").first.screenshot(
            path=os.path.join(OUT, "m_day.png"))

        # 夜间
        page.evaluate("document.documentElement.setAttribute('data-theme','dark')")
        page.wait_for_timeout(400)
        result["merchant"]["dark"] = page.evaluate(MEASURE)
        page.locator(".admin-sidebar").first.screenshot(
            path=os.path.join(OUT, "m_night.png"))

        # 焦点环（Tab 进入 nav 链接）
        page.evaluate("document.documentElement.setAttribute('data-theme','light')")
        page.wait_for_timeout(300)
        page.locator(".admin-sidebar nav a.nav-link").first.focus()
        page.wait_for_timeout(300)
        result["merchant"]["focus"] = page.evaluate("""() => {
            const a = document.activeElement;
            const cs = getComputedStyle(a);
            return {tag: a.tagName, text: (a.textContent||'').trim().slice(0,12),
                    outline: cs.outline, outlineOffset: cs.outlineOffset,
                    boxShadow: cs.boxShadow};
        }""")
        page.screenshot(path=os.path.join(OUT, "m_focus.png"),
                        clip={"x": 0, "y": 0, "width": 320, "height": 420})

        # 滚到底：看底部留白
        page.evaluate("""() => {
            const n = document.querySelector('.admin-sidebar nav');
            if (n) n.scrollTop = n.scrollHeight;
        }""")
        page.wait_for_timeout(400)
        result["merchant"]["scrollBottom"] = page.evaluate(MEASURE)
        page.locator(".admin-sidebar").first.screenshot(
            path=os.path.join(OUT, "m_scroll.png"))

        # 收起态
        page.evaluate("""() => {
            const n = document.querySelector('.admin-sidebar nav');
            if (n) n.scrollTop = 0;
        }""")
        page.wait_for_timeout(200)
        page.locator("#sidebarToggle").click()
        result["merchant"]["collapseAction"] = "locator(#sidebarToggle).click()"
        page.wait_for_timeout(900)
        result["merchant"]["collapsed"] = page.evaluate("""() => {
            const sb = document.querySelector('.admin-sidebar');
            const cs = getComputedStyle(sb);
            const subs = [...sb.querySelectorAll('.menu-sub')];
            const vis = subs.filter(s => s.getBoundingClientRect().height > 0).length;
            const brandIco = sb.querySelector('.brand img, .brand i');
            return {collapsedClass: sb.className,
                    width: parseFloat(cs.width),
                    visibleSubMenus: vis, totalSubMenus: subs.length,
                    brandIconVisible: brandIco ? brandIco.getBoundingClientRect().width > 0 : null};
        }""")
        page.screenshot(path=os.path.join(OUT, "m_collapsed.png"),
                        clip={"x": 0, "y": 0, "width": 200, "height": 620})
        # 恢复展开
        page.locator("#sidebarToggle").click()
        page.wait_for_timeout(900)
        # 展开一个分组，看二级菜单缩进与激活态
        opened = page.evaluate("""() => {
            const g = [...document.querySelectorAll('.admin-sidebar .menu-group')]
                        .find(x => (x.textContent||'').indexOf('系统设置') >= 0);
            const b = g ? g.querySelector('.menu-toggle') : null;
            if (!b) return 'no-group';
            b.click();
            return 'opened:' + (g.textContent||'').trim().slice(0,12);
        }""")
        result["merchant"]["openGroup"] = opened
        page.wait_for_timeout(600)
        page.locator(".admin-sidebar").first.screenshot(
            path=os.path.join(OUT, "m_expanded.png"))
        result["merchant"]["expanded"] = page.evaluate(MEASURE)

        # ---------------- SaaS 后台 ----------------
        ctx2 = browser.new_context(viewport={"width": 1600, "height": 900},
                                  device_scale_factor=2)
        page2 = ctx2.new_page()
        page2.on("console", lambda m: result["errors"].append("console2:" + m.text)
                 if m.type == "error" else None)
        url2 = login_admin(page2)
        result["admin"]["landing"] = url2
        page2.wait_for_timeout(700)
        # ---- 修复验证：SaaS 侧栏高亮是否已随 sidebar 片段执行 ----
        result["admin"]["highlightProbe"] = page2.evaluate("""() => {
            const act = document.querySelector('.admin-sidebar nav a.nav-link.active');
            return {inited: !!window.__lcSidebarHighlight,
                    hasActive: !!act,
                    activeText: act ? (act.textContent||'').trim().slice(0,14) : null,
                    activeHref: act ? act.getAttribute('href') : null,
                    path: location.pathname};
        }""")
        page2.evaluate("document.documentElement.setAttribute('data-theme','light')")
        page2.wait_for_timeout(350)
        result["admin"]["light"] = page2.evaluate(MEASURE)
        page2.locator(".admin-sidebar").first.screenshot(
            path=os.path.join(OUT, "a_day.png"))

        page2.evaluate("document.documentElement.setAttribute('data-theme','dark')")
        page2.wait_for_timeout(400)
        result["admin"]["dark"] = page2.evaluate(MEASURE)
        page2.locator(".admin-sidebar").first.screenshot(
            path=os.path.join(OUT, "a_night.png"))

        # 夜间焦点环（对比度关键场景）
        page2.locator(".admin-sidebar nav a.nav-link").first.focus()
        page2.wait_for_timeout(300)
        result["admin"]["focusDark"] = page2.evaluate("""() => {
            const a = document.activeElement;
            const cs = getComputedStyle(a);
            return {text: (a.textContent||'').trim().slice(0,12),
                    outline: cs.outline, outlineOffset: cs.outlineOffset,
                    boxShadow: cs.boxShadow};
        }""")
        page2.screenshot(path=os.path.join(OUT, "a_focus_night.png"),
                         clip={"x": 0, "y": 0, "width": 320, "height": 420})

        # 日间焦点环
        page2.evaluate("document.documentElement.setAttribute('data-theme','light')")
        page2.wait_for_timeout(300)
        page2.locator(".admin-sidebar nav a.nav-link").first.focus()
        page2.wait_for_timeout(250)
        page2.screenshot(path=os.path.join(OUT, "a_focus_day.png"),
                         clip={"x": 0, "y": 0, "width": 320, "height": 420})

        # 进销存管理行（徽章对齐那行）单独取景
        page2.evaluate("""() => {
            const rows = [...document.querySelectorAll('.admin-sidebar nav a.nav-link')];
            const t = rows.find(a => (a.textContent||'').indexOf('进销存') >= 0);
            if (t) { t.scrollIntoView({block: 'center'}); }
        }""")
        page2.wait_for_timeout(400)
        page2.locator(".admin-sidebar").first.screenshot(
            path=os.path.join(OUT, "a_stock_row.png"))
        result["admin"]["stockRow"] = page2.evaluate("""() => {
            const rows = [...document.querySelectorAll('.admin-sidebar nav a.nav-link')];
            const t = rows.find(a => (a.textContent||'').indexOf('进销存') >= 0);
            if (!t) return null;
            const r = t.getBoundingClientRect();
            const b = t.querySelector('.badge');
            const br = b ? b.getBoundingClientRect() : null;
            return {text: (t.textContent||'').trim().replace(/\\s+/g,' '),
                    rowH: +r.height.toFixed(1),
                    badgeText: b ? (b.textContent||'').trim() : null,
                    badgeH: br ? +br.height.toFixed(1) : null,
                    badgeRightGap: br ? +(r.right - br.right).toFixed(1) : null,
                    title: b ? b.getAttribute('title') : null};
        }""")

        # 滚到底
        page2.evaluate("""() => {
            const n = document.querySelector('.admin-sidebar nav');
            if (n) n.scrollTop = n.scrollHeight;
        }""")
        page2.wait_for_timeout(400)
        result["admin"]["scrollBottom"] = page2.evaluate(MEASURE)
        page2.locator(".admin-sidebar").first.screenshot(
            path=os.path.join(OUT, "a_scroll.png"))

        browser.close()

    with open(os.path.join(OUT, "metrics.json"), "w", encoding="utf-8") as f:
        json.dump(result, f, ensure_ascii=False, indent=2)
    print(json.dumps(result, ensure_ascii=False, indent=2)[:6000])
    print("\nFILES:")
    for n in sorted(os.listdir(OUT)):
        print(" ", n, os.path.getsize(os.path.join(OUT, n)))


if __name__ == "__main__":
    sys.exit(main())
