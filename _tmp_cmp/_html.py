# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright
with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-sandbox','--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width':1500,'height':1100}, ignore_https_errors=True)
    pg = ctx.new_page()
    pg.goto('https://lenscabin.com/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]','sjdz'); pg.fill('input[name=password]','admin321'); pg.click('button')
    pg.wait_for_timeout(2000)
    pg.goto('https://lenscabin.com/merchant/decorations', wait_until='domcontentloaded')
    pg.wait_for_timeout(1500)
    html = pg.content()
    open(r'D:/workspace-java/lenscabin-platform/_tmp_cmp/rendered.html','w',encoding='utf-8').write(html)
    # 打印 body 开头 1200 字符
    i = html.find('<body')
    print(html[i:i+1500])
    b.close()
