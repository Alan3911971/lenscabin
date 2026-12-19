# -*- coding: utf-8 -*-
"""生产真机级验证：登录导购账号 → 用本地新版 page-home.js 替换线上（仅浏览器内拦截）→ 截图首页。
只读：不动服务器文件，不改数据库。用完删除。"""
import sys, json, os
from playwright.sync_api import sync_playwright

BASE = "https://lenscabin.com/storeapp/"
# 凭据走环境变量（不把测试口令写进仓库）：APP_TEST_U / APP_TEST_P
USER, PWD = os.environ.get("APP_TEST_U", ""), os.environ.get("APP_TEST_P", "")
if not USER or not PWD:
    raise SystemExit("需要环境变量 APP_TEST_U / APP_TEST_P（店员端测试账号）")

def main():
    new_js = open("/tmp/ph_new.js", encoding="utf-8").read()
    out = {}
    with sync_playwright() as p:
        b = p.chromium.launch(args=["--no-sandbox"])
        ctx = b.new_context(viewport={"width": 390, "height": 844}, device_scale_factor=2,
                            user_agent=("Mozilla/5.0 (Linux; Android 12; Pixel 5) AppleWebKit/537.36 "
                                        "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"))
        page = ctx.new_page()
        errs = []
        page.on("console", lambda m: errs.append("console:" + m.text[:160]) if m.type == "error" else None)
        page.on("pageerror", lambda e: errs.append("pageerror:" + str(e)[:160]))

        # 只替换 page-home.js，其余全走线上真文件
        page.route("**/page-home.js*", lambda route: route.fulfill(
            status=200, content_type="application/javascript; charset=utf-8", body=new_js))

        page.goto(BASE + "login.html", wait_until="domcontentloaded", timeout=40000)
        page.wait_for_timeout(800)
        page.fill("#u", USER)
        page.fill("#p", PWD)
        page.click("#go")
        page.wait_for_timeout(3500)
        out["url_after_login"] = page.url

        if "home.html" not in page.url:
            page.goto(BASE + "home.html", wait_until="domcontentloaded", timeout=40000)
        page.wait_for_timeout(5000)

        # 读出雷达 6 格与待办条 4 格的实际文本
        out["radar"] = page.evaluate("""() => {
            const box = document.querySelector('.radar');
            if (!box) return null;
            return Array.from(box.children).map(c => ({
                k: (c.querySelector('.k')||{}).textContent,
                v: (c.querySelector('.v')||{}).textContent,
                d: (c.querySelector('.d')||{}).textContent,
                tip: c.getAttribute('title') || ''
            }));
        }""")
        out["radar_em"] = page.evaluate("""() => {
            const gs = document.querySelectorAll('.scroll .grp');
            for (const g of gs) {
                const b = g.querySelector('b');
                if (b && b.textContent.replace(/\\s/g,'') === '经营雷达') {
                    const em = g.querySelector('em'); return em ? em.textContent : '';
                }
            }
            return 'notfound';
        }""")
        out["ledger"] = page.evaluate("""() => {
            const l = document.querySelector('.ledger');
            if (!l) return null;
            return Array.from(l.children).map(c => ({
                n: (c.querySelector('.n')||{}).textContent,
                l: (c.querySelector('.l')||{}).textContent,
                tip: c.getAttribute('title') || ''
            }));
        }""")
        out["todo_grp"] = page.evaluate("""() => {
            const g = document.querySelector('.scroll .grp b');
            const out = [];
            document.querySelectorAll('.scroll .grp').forEach(x => {
                const b = x.querySelector('b'), em = x.querySelector('em');
                out.push((b?b.textContent:'') + '=' + (em?em.textContent:''));
            });
            return out.slice(0, 6);
        }""")
        out["errors"] = errs[:10]

        page.screenshot(path="/tmp/home_verify.png", full_page=False)
        b.close()
    print(json.dumps(out, ensure_ascii=False, indent=1))

if __name__ == "__main__":
    main()
