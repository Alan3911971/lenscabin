from playwright.sync_api import sync_playwright
import json
for name in ['orders','profile','member']:
    with sync_playwright() as pw:
        b=pw.chromium.launch(); ctx=b.new_context()
        pg=ctx.new_page()
        scripts_seen=[]; reqs=[]
        pg.on('request', lambda r: reqs.append((r.url.replace('https://lenscabin.com',''), None)) if '/js/' in r.url else None)
        pg.on('pageerror', lambda e: None)
        pg.goto('https://lenscabin.com/%s.html'%name, wait_until='load', timeout=45000)
        pg.wait_for_timeout(1500)
        info=pg.evaluate("""(function(){
            var ss=[],n=[];
            for (var i=0;i<document.scripts.length;i++){
              var s=document.scripts[i];
              ss.push({src: s.src?s.src.replace('https://lenscabin.com',''):'(inline)', len: (s.textContent||'').length});
            }
            return {scripts:ss,
                    updateCartBadge: typeof updateCartBadge,
                    syncCart: typeof syncCartWithServer,
                    scriptOpenCount: (document.documentElement.innerHTML.match(/<script/g)||[]).length,
                    scriptCloseCount: (document.documentElement.innerHTML.match(/<\\/script>/g)||[]).length};
        })()""")
        print('='*72); print('###',name)
        print('  document.scripts:')
        for s in info['scripts']: print('     %-34s len=%s' % (s['src'], s['len']))
        print('  typeof updateCartBadge =', info['updateCartBadge'])
        print('  typeof syncCart        =', info['syncCart'])
        print('  <script 开标签=%d  </script> 闭标签=%d' % (info['scriptOpenCount'], info['scriptCloseCount']))
        print('  /js/ 请求:', [u for u,_ in reqs])
        b.close()
