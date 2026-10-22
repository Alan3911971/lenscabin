import sys
from playwright.sync_api import sync_playwright

VER = '20261021b'
BASE = 'https://lenscabin.com/storeapp/'
pages = ['login', 'todo', 'order', 'ship', 'records']

with sync_playwright() as p:
    b = p.chromium.launch(headless=True, args=['--no-sandbox','--disable-gpu','--disable-dev-shm-usage','--no-zygote'])
    pg = b.new_page(viewport={'width':390,'height':844}, device_scale_factor=2)
    errors = []
    pg.on('console', lambda m: errors.append(m.type+': '+m.text) if m.type in ('error','warning') else None)
    pg.on('pageerror', lambda e: errors.append('PAGEERR: '+str(e)))
    # login li/123123
    pg.goto(BASE+'login.html?v='+VER, wait_until='load', timeout=20000)
    pg.fill('#u','li'); pg.fill('#p','123123')
    pg.click('#go')
    pg.wait_for_timeout(2500)
    for name in pages:
        url = BASE + name + '.html?v=' + VER
        try:
            pg.goto(url, wait_until='load', timeout=20000)
            pg.wait_for_timeout(1800)
            pg.screenshot(path='/tmp/cmp_%s.png' % name)
            print('shot', name, 'ok')
        except Exception as e:
            print('shot', name, 'ERR', repr(e))
    # report computed styles of key chrome on order/ship/records vs todo
    for name in ['order','ship','records','todo']:
        pg.goto(BASE+name+'.html?v='+VER, wait_until='load', timeout=20000)
        pg.wait_for_timeout(1200)
        info = pg.evaluate("""() => {
          const out = {};
          const tb = document.querySelector('.topbar, .nav');
          const tab = document.querySelector('.tabbar');
          if (tb) { const s=getComputedStyle(tb); out.topbar_bg=s.backgroundColor; out.topbar_pos=s.position; }
          if (tab) { const s=getComputedStyle(tab); out.tabbar_bg=s.backgroundColor; out.tabbar_pos=s.position; }
          const body=getComputedStyle(document.body); out.body_bg=body.backgroundColor;
          return out;
        }""")
        print(name, info)
    print('ERRORS', errors[:10])
    b.close()
