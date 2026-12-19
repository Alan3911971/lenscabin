# -*- coding: utf-8 -*-
import sys
from playwright.sync_api import sync_playwright
sys.stdout.reconfigure(encoding='utf-8')
with sync_playwright() as p:
    b = p.chromium.launch(headless=True, args=['--no-sandbox','--disable-dev-shm-usage','--disable-gpu'])
    pg = b.new_context(viewport={'width':1200,'height':800}).new_page()
    try:
        pg.goto('http://127.0.0.1:8090/merchant/login', timeout=45000, wait_until='domcontentloaded')
        print('TITLE =', pg.title(), flush=True)
        c = pg.content()
        print('LEN =', len(c), flush=True)
        print('HAS_INPUT =', 'input' in c.lower(), flush=True)
        print('SNIP =', c[:300].replace('\n',' '), flush=True)
    except Exception as e:
        print('ERR =', type(e).__name__, str(e)[:200], flush=True)
    b.close()
print('DONE')
