# -*- coding: utf-8 -*-
"""预览：把新版 launch.html 的主内容区替换进生产页（保留 layout 全部样式），截图。

只读：不改 jar、不改数据库、不重启服务。页面只在这个浏览器上下文里被替换。
"""
import re, os
from playwright.sync_api import sync_playwright

BASE = 'http://127.0.0.1:8090'
OUT = '/opt/lenscabin/_verify_shots'
os.makedirs(OUT, exist_ok=True)

src = open('/tmp/launch_new.html', encoding='utf-8').read()
marker = '<div style="flex:1;background:var(--bg);padding:20px;'
start = src.index(marker)
depth = 0
end = None
for m in re.finditer(r'<div\b|</div>', src[start:]):
    if m.group(0) == '</div>':
        depth -= 1
        if depth == 0:
            end = start + m.end()
            break
    else:
        depth += 1
frag = src[start:end]
print('FRAG len =', len(frag))

with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-zygote', '--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1500, 'height': 1100})
    pg = ctx.new_page()
    errs = []
    pg.on('pageerror', lambda e: errs.append(str(e)))

    pg.goto(BASE + '/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]', 'sjdz')
    pg.fill('input[name=password]', 'admin321')
    pg.click('button[type=submit]')
    pg.wait_for_timeout(5000)

    pg.goto(BASE + '/merchant/ai/launch?_t=' + str(int(os.times()[4] * 1000)), wait_until='commit')
    pg.wait_for_timeout(6000)
    pg.screenshot(path=OUT + '/launch_before.png', full_page=True)
    print('BEFORE shot ok, url=', pg.url)

    ok = pg.evaluate("""(f) => {
        var el = document.querySelector('div[style*="flex:1;background:var(--bg)"]');
        if (!el) return 'no-container';
        el.outerHTML = f;
        var wm = document.getElementById('aiDemoWatermark');
        if (wm) wm.textContent = '未接入广告账户（本页无投放数据）';
        var fl = document.getElementById('aiModeFlag');
        if (fl) fl.textContent = '未接入广告账户';
        return 'replaced';
    }""", frag)
    print('REPLACE:', ok)
    pg.wait_for_timeout(1500)
    pg.screenshot(path=OUT + '/launch_after.png', full_page=True)
    print('AFTER shot ok')

    # 断言：假数据是否清零
    txt = pg.evaluate("document.body.innerText")
    for kw in ['¥1,286', '45.2万', '8,432', '3.2%', '近视镜种草计划 A', '儿童镜开学季推广', '太阳镜夏季营销', '投放中']:
        if kw in txt:
            print('  [FAIL] 仍有假数据:', kw)
    for kw in ['还没有接入任何广告账户', '接入条件', '企业注册满 6 个月']:
        print(('  [OK] ' if kw in txt else '  [MISS] ') + kw)
    print('ERRORS:', errs[:5] if errs else 'none')
    b.close()
