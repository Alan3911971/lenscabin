from playwright.sync_api import sync_playwright
with sync_playwright() as pw:
    b=pw.chromium.launch()
    for n in ['login','member','orders','profile','fission-member','discover','after-sale']:
        ctx=b.new_context(viewport={'width':1280,'height':900})   # 全新 context = 无缓存
        pg=ctx.new_page()
        errs=[]
        pg.on('pageerror', lambda e: errs.append(str(e)[:80]))
        pg.goto('https://lenscabin.com/%s.html'%n, wait_until='load', timeout=45000)
        pg.wait_for_timeout(2000)
        fin=pg.url.replace('https://lenscabin.com','')
        print('%-15s -> %-30s %s' % (n, fin, errs[0] if errs else 'none'))
        ctx.close()
    b.close()
