from playwright.sync_api import sync_playwright
PAGES=['index','products','product','cart','checkout','orders','order','member','login',
       'addresses','profile','after-sale','tryon','brand-story','discover','new-launch',
       'fission','fission-member','shop']
with sync_playwright() as pw:
    b=pw.chromium.launch(); ctx=b.new_context(viewport={'width':1280,'height':900})
    ctx.add_init_script("localStorage.setItem('lenscabin_cart',JSON.stringify([{id:1,qty:2},{id:2,qty:3}]));")
    rows=[]
    for n in PAGES:
        errs=[]; pg=ctx.new_page()
        pg.on('pageerror', lambda e: errs.append(str(e)[:80]))
        pg.goto('https://lenscabin.com/%s.html'%n, wait_until='load', timeout=45000)
        pg.wait_for_timeout(1600)
        fin=pg.url.replace('https://lenscabin.com','')
        cb=pg.evaluate("(function(){var e=document.getElementById('cartBadge');var c=document.getElementById('cb');return (e?e.textContent:'-')+'/'+(c?c.textContent:'-')})()")
        rows.append((n,fin,errs[0] if errs else 'none',cb))
        pg.close()
    b.close()
print('%-16s %-26s %-8s %s'%('PAGE','跳转后(pageerror归属)','角标cb','错误'))
print('-'*95)
bad=[]
for n,fin,err,cb in rows:
    tag = fin if fin!='/%s.html'%n else '(本页)'
    # 错误归属：若跳转了，错误来自跳转后的页
    owner = fin if err!='none' else ''
    print('%-16s %-26s %-8s %s'%(n, tag, cb, err))
    if err!='none': bad.append((n,fin,err))
print()
print('=== 仍有运行期错误 ===')
seen=set()
for n,fin,err in bad:
    key=(fin,err)
    if fin.startswith('/login'):
        mark=' ← 真实来源：%s' % fin
    else:
        mark=''
    print('  %-14s -> %-22s %s%s'%(n,fin,err,mark))
