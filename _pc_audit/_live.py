from playwright.sync_api import sync_playwright
import json
PAGES = ['after-sale','addresses','brand-story','new-launch','fission','index']
out={}
with sync_playwright() as pw:
    b=pw.chromium.launch()
    ctx=b.new_context(viewport={'width':1280,'height':900})
    for name in PAGES:
        errs=[]; cerr=[]
        pg=ctx.new_page()
        pg.on('pageerror', lambda e: errs.append(str(e)[:160]))
        pg.on('console', lambda m: cerr.append(m.text[:160]) if m.type=='error' else None)
        # 预置：已登录 + 购物车有1件
        ctx.add_init_script("localStorage.setItem('lenscabin_phone','13800000000');localStorage.setItem('lenscabin_cart',JSON.stringify([{id:1,qty:2}]));")
        pg.goto('https://lenscabin.com/%s.html'%name, wait_until='load', timeout=45000)
        pg.wait_for_timeout(2200)
        txt=pg.evaluate("document.body.innerText.replace(/\\s+/g,' ').trim()")[:260]
        cb=pg.evaluate("(function(){var e=document.getElementById('cb');return e?e.textContent:null})()")
        out[name]={'pageerror':errs,'console_err':cerr[:4],'cart_badge':cb,'text_head':txt}
        print('='*80)
        print('###',name)
        print('  pageerror :', errs if errs else 'none')
        print('  console   :', cerr[:3] if cerr else 'none')
        print('  #cb 角标  :', cb)
        print('  body 文本 :', txt[:220])
        pg.close()
    b.close()
json.dump(out, open('_pc_audit/_live.json','w',encoding='utf-8'), ensure_ascii=False, indent=1)
