# -*- coding: utf-8 -*-
"""生产实测颜色选择：渲染 / 点击切换 / 加购带色（首页 + 详情页）"""
from playwright.sync_api import sync_playwright

BASE = "https://lenscabin.com"

def dump(page, tag):
    rows = page.evaluate("""() => {
        return Array.from(document.querySelectorAll('.pcard')).slice(0,3).map(c => ({
            name: (c.querySelector('.pname')||{}).textContent || '',
            dots: Array.from(c.querySelectorAll('.cdot')).map(d => ({
                color: d.getAttribute('data-color'),
                on: d.classList.contains('on')
            }))
        }));
    }""")
    print("[%s] 首页卡片色点:" % tag)
    for r in rows:
        on = [d['color'] for d in r['dots'] if d['on']]
        print("   ", r['name'][:16], "dots=%d" % len(r['dots']), "选中=%s" % on)

with sync_playwright() as p:
    b = p.chromium.launch(args=["--no-sandbox", "--no-zygote"])
    ctx = b.new_context(viewport={"width": 1440, "height": 900},
                        device_scale_factor=2, ignore_https_errors=True)
    page = ctx.new_page()
    errs = []
    page.on("console", lambda m: errs.append(m.text) if m.type == "error" else None)
    page.on("pageerror", lambda e: errs.append("PAGEERROR: " + str(e)))

    # ============ 首页 ============
    page.goto(BASE + "/", wait_until="networkidle", timeout=60000)
    page.wait_for_timeout(3000)
    dump(page, "初始")

    # 伪造登录态（addToCart 校验 lenscabin_token）
    page.evaluate("() => { localStorage.setItem('lenscabin_token','verify_tmp'); localStorage.removeItem('lenscabin_cart'); }")

    # 点第 1 张卡的第 3 个色点（银色 #c0c0c0）
    page.evaluate("""() => {
        const card = document.querySelector('.pcard');
        const dots = card.querySelectorAll('.cdot');
        dots[2].click();
    }""")
    page.wait_for_timeout(400)
    after = page.evaluate("""() => {
        const card = document.querySelector('.pcard');
        return Array.from(card.querySelectorAll('.cdot')).map(d => ({c:d.getAttribute('data-color'), on:d.classList.contains('on')}));
    }""")
    print("[点击第3个色点后] 选中 =", [d['c'] for d in after if d['on']])

    # 加购
    page.evaluate("""() => {
        const card = document.querySelector('.pcard');
        card.querySelector('.btn-add-cart').click();
    }""")
    page.wait_for_timeout(1200)
    cart = page.evaluate("() => JSON.parse(localStorage.getItem('lenscabin_cart') || '[]')")
    print("[首页加购] cart =", cart)

    card = page.query_selector(".pcard")
    if card:
        card.screenshot(path="/tmp/cp_card.png")

    # ============ 详情页 ============
    page.goto(BASE + "/product.html?id=1", wait_until="networkidle", timeout=60000)
    page.wait_for_timeout(3000)
    opts = page.evaluate("""() => {
        const box = document.getElementById('colorOptions');
        if (!box) return null;
        return Array.from(box.querySelectorAll('.c-item')).map(e => ({
            color: e.getAttribute('data-color'), on: e.classList.contains('on')
        }));
    }""")
    print("[详情页] 色板 =", opts)

    if opts:
        # 选第 2 个（棕 #8b7355）
        page.evaluate("""() => {
            const items = document.querySelectorAll('#colorOptions .c-item');
            items[1].click();
        }""")
        page.wait_for_timeout(400)
        print("[详情页点击第2个后] pickedColor =", page.evaluate("() => window.pickedColor()"))
        page.evaluate("() => { localStorage.removeItem('lenscabin_cart'); }")
        page.evaluate("() => detailAddToCart()")
        page.wait_for_timeout(1200)
        cart2 = page.evaluate("() => JSON.parse(localStorage.getItem('lenscabin_cart') || '[]')")
        print("[详情页加购] cart =", cart2)

        box = page.query_selector("#colorOptions")
        if box:
            box.screenshot(path="/tmp/cp_detail.png")

    # 清理测试痕迹
    page.evaluate("() => { localStorage.removeItem('lenscabin_token'); localStorage.removeItem('lenscabin_cart'); }")
    print("console errors:", [e for e in errs if 'favicon' not in e][:5])
    b.close()
print("OK")
