from playwright.sync_api import sync_playwright
with sync_playwright() as pw:
    b=pw.chromium.launch()
    for label, pre in [('未登录', None), ('已登录', '13800000000')]:
        ctx=b.new_context(viewport={'width':1280,'height':900})
        if pre:
            ctx.add_init_script("localStorage.setItem('lenscabin_phone','%s');"%pre)
        pg=ctx.new_page(); errs=[]
        pg.on('pageerror', lambda e: errs.append(str(e)[:90]))
        pg.goto('https://lenscabin.com/after-sale.html', wait_until='load', timeout=45000)
        pg.wait_for_timeout(2500)
        txt=pg.evaluate("document.body.innerText.replace(/\\s+/g,' ').trim()")
        print('='*80)
        print('### after-sale (%s)'%label)
        print('  title  :', pg.title())
        print('  pageerror:', errs if errs else 'none')
        print('  页面文本:', txt[:230])
        # 逐个点 Tab，确认无报错
        tabs=pg.query_selector_all('.tab-btn')
        for i,tb in enumerate(tabs):
            tb.click(); pg.wait_for_timeout(350)
        print('  点击全部5个Tab后错误:', errs if errs else 'none')
        print('  切换后文本:', pg.evaluate("document.getElementById('listContainer').innerText.replace(/\\s+/g,' ').trim()")[:150])
        ctx.close()
    b.close()
