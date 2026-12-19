from playwright.sync_api import sync_playwright
PLAN=[('brand-story',None),('new-launch',None),('addresses',None),('index',None)]
with sync_playwright() as pw:
    b=pw.chromium.launch(); ctx=b.new_context(viewport={'width':1280,'height':900})
    ctx.add_init_script("localStorage.setItem('lenscabin_phone','13800000000');localStorage.setItem('lenscabin_cart',JSON.stringify([{id:1,qty:2},{id:2,qty:3}]));")
    for name,_ in PLAN:
        errs=[]; pg=ctx.new_page()
        pg.on('pageerror', lambda e: errs.append(str(e)[:120]))
        pg.goto('https://lenscabin.com/%s.html'%name, wait_until='load', timeout=45000)
        pg.wait_for_timeout(1800)
        cb=pg.evaluate("(function(){var e=document.getElementById('cb');return e?e.textContent:'(无此元素)'})()")
        sf=pg.evaluate("typeof showForm")
        op=pg.evaluate("typeof op")
        print('%-14s pageerror=%-40s #cb=%-4s showForm=%-10s op()=%s' % (
            name, (errs[0] if errs else 'none'), cb, sf, op))
        if name=='addresses':
            # 实测：点击「+ 新增地址」能否打开表单
            try:
                pg.click('.add-btn', timeout=4000); pg.wait_for_timeout(700)
                vis=pg.evaluate("(function(){var o=document.getElementById('formOverlay');return o?getComputedStyle(o).display:'(无)'})()")
                print('                 -> 点击「+ 新增地址」后表单层 display =', vis)
            except Exception as e:
                print('                 -> 点击失败:', str(e)[:100])
        pg.close()
    b.close()
