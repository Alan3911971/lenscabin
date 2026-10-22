from playwright.sync_api import sync_playwright
import json
with sync_playwright() as pw:
    b=pw.chromium.launch(); ctx=b.new_context()
    pg=ctx.new_page()
    det=[]
    def on_err(e):
        try: det.append({'name':type(e).__name__,'msg':str(e),'stack':(e.stack or '')[:800]})
        except: pass
    pg.on('pageerror', on_err)
    pg.add_init_script("""
      window.__errs=[];
      window.addEventListener('error', function(ev){
        window.__errs.push({msg:ev.message, src:ev.filename, line:ev.lineno, col:ev.colno});
      });
    """)
    pg.goto('https://lenscabin.com/addresses.html', wait_until='load', timeout=45000)
    pg.wait_for_timeout(2000)
    print('=== pageerror 对象 ===')
    print(json.dumps(det, ensure_ascii=False, indent=1)[:1500])
    print()
    print('=== window.onerror ===')
    print(json.dumps(pg.evaluate('window.__errs||[]'), ensure_ascii=False, indent=1)[:1200])
    b.close()
