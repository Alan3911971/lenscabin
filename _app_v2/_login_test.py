import sys, time
from playwright.sync_api import sync_playwright

BASE = 'https://lenscabin.com/storeapp'
VER = '20261021b'
U, P = 'li', '123123'

errors = []
console_errs = []

with sync_playwright() as p:
    b = p.chromium.launch(headless=True, args=['--no-sandbox','--disable-gpu','--disable-dev-shm-usage','--no-zygote'])
    ctx = b.new_context(viewport={'width':390,'height':844}, device_scale_factor=2)
    pg = ctx.new_page()
    pg.on('pageerror', lambda e: errors.append('PAGEERROR: ' + str(e)))
    pg.on('console', lambda m: console_errs.append(m.type + ': ' + m.text) if m.type in ('error','warning') else None)

    # 1) login page
    pg.goto(f'{BASE}/login.html?v={VER}', wait_until='load', timeout=30000)
    pg.wait_for_timeout(1000)
    # confirm AppGo is defined on login page (proves app.js?v loaded)
    has_appgo = pg.evaluate("typeof AppGo")
    print('login typeof AppGo =', has_appgo)
    pg.screenshot(path='/tmp/shot_login.png')

    # 2) fill + submit
    pg.fill('#u', U)
    pg.fill('#p', P)
    pg.click('#go')

    # 3) wait for post-login nav (todo.html)
    try:
        pg.wait_for_url('**/todo.html*', timeout=30000)
        print('navigated to todo.html OK')
    except Exception as e:
        print('wait todo timeout:', e)
    pg.wait_for_timeout(3500)  # let data render

    # what page are we on?
    print('current url:', pg.url)
    todo_appgo = pg.evaluate("typeof AppGo")
    print('todo typeof AppGo =', todo_appgo)
    # detect redirect back to login (means token failed)
    if 'login.html' in pg.url:
        print('!! ended on login.html -> login likely failed. err text:',
              pg.evaluate("document.getElementById('err') ? document.getElementById('err').textContent : ''"))
    pg.screenshot(path='/tmp/shot_todo.png', full_page=False)

    # 4) visit other post-login pages (same context keeps the token)
    pages = ['me.html','orders.html','records.html','processing.html','ship.html','refunds.html','fission.html','chat.html','change-password.html']
    for name in pages:
        try:
            pg.goto(f'{BASE}/{name}?v={VER}', wait_until='load', timeout=30000)
            pg.wait_for_timeout(2500)
            if 'login.html' in pg.url:
                print(f'{name}: REDIRECTED to login')
                continue
            pg.screenshot(path=f'/tmp/shot_{name.replace(".html","")}.png')
            print(f'{name}: shot OK (url={pg.url.split("?")[0].split("/")[-1]})')
        except Exception as e:
            print(f'{name}: ERR {e}')

    b.close()

print('--- PAGE ERRORS ---')
for e in errors: print(e)
print('--- CONSOLE errors/warnings ---')
for e in console_errs: print(e)
print('DONE')
