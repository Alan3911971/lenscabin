# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright
OUT = r'D:/workspace-java/lenscabin-platform/_tmp_cmp'
errors = []

with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-sandbox','--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width':1500,'height':1100}, ignore_https_errors=True)
    pg = ctx.new_page()
    pg.on('console', lambda m: errors.append('CONSOLE '+m.type+': '+m.text) if m.type=='error' else None)
    pg.on('pageerror', lambda e: errors.append('PAGEERROR: '+str(e)))

    pg.goto('https://lenscabin.com/merchant/login', wait_until='domcontentloaded', timeout=30000)
    pg.fill('input[name=username]', 'sjdz')
    pg.fill('input[name=password]', 'admin321')
    pg.click('button')
    pg.wait_for_load_state('domcontentloaded')
    pg.wait_for_timeout(2000)
    print('登录后 URL:', pg.url)

    r = pg.goto('https://lenscabin.com/merchant/decorations', wait_until='domcontentloaded', timeout=30000)
    print('decorations HTTP:', r.status)
    pg.wait_for_timeout(2500)
    print('最终 URL:', pg.url)
    pg.screenshot(path=OUT+r'\_decorations.png', full_page=True)

    # 结构核对
    checks = {
        '页面标题含页面装修': pg.locator('h4', has_text='页面装修').count(),
        '轮播图行数': pg.locator('.dc-row').count(),
        '轮播缩略图数': pg.locator('.dc-thumb img').count(),
        '分享封面预览': pg.locator('#cvBox img').count(),
        '封面输入框值': pg.input_value('#cvInput') if pg.locator('#cvInput').count() else '(无)',
        '添加按钮': pg.locator('#bnAdd').count(),
        '保存按钮': pg.locator('button[type=submit]').count(),
        '模块开关数': pg.locator('input[name^=show]').count(),
        '启用单选框选中': pg.is_checked('input[name=shareCoverEnabled][value="1"]') if pg.locator('input[name=shareCoverEnabled][value="1"]').count() else None,
    }
    for k,v in checks.items():
        print(f'  {k:16} {v}')
    b.close()

print('--- console 错误 ---')
print('\n'.join(errors) if errors else 'NONE')
