from playwright.sync_api import sync_playwright
PAGES=['index','products','product','cart','checkout','orders','order','member','login',
       'addresses','profile','after-sale','tryon','brand-story','discover','new-launch',
       'fission','fission-member','shop']
with sync_playwright() as pw:
    b=pw.chromium.launch(); ctx=b.new_context(viewport={'width':1280,'height':900})
    ctx.add_init_script("localStorage.setItem('lenscabin_phone','13800000000');localStorage.setItem('lenscabin_cart',JSON.stringify([{id:1,qty:2},{id:2,qty:3}]));")
    bad=[]
    print('%-16s %-10s %-8s %s'%('PAGE','pageerror','#cb','备注'))
    print('-'*70)
    for n in PAGES:
        errs=[]; pg=ctx.new_page()
        pg.on('pageerror', lambda e: errs.append(str(e)[:70]))
        pg.goto('https://lenscabin.com/%s.html'%n, wait_until='load', timeout=45000)
        pg.wait_for_timeout(1500)
        cb=pg.evaluate("(function(){var e=document.getElementById('cb');return e?e.textContent:'-'})()")
        note=''
        if n in ('addresses','profile'):
            note='cart-sync已加载=%s'%pg.evaluate("typeof syncCartWithServer==='function'")
        if errs: bad.append((n,errs[0]))
        print('%-16s %-10s %-8s %s'%(n, errs[0][:9] if errs else 'none', cb, note))
        pg.close()
    b.close()
    print()
    print('=== 仍有 pageerror 的页面 ===')
    for n,e in bad: print('  %-16s %s'%(n,e))
    if not bad: print('  无')
