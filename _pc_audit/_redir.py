from playwright.sync_api import sync_playwright
with sync_playwright() as pw:
    b=pw.chromium.launch(); ctx=b.new_context()
    for name in ['orders','member','login','profile','discover','fission-member']:
        pg=ctx.new_page()
        pg.goto('https://lenscabin.com/%s.html'%name, wait_until='load', timeout=45000)
        pg.wait_for_timeout(1800)
        print('%-16s start=%-24s final=%s' % (name, '/%s.html'%name, pg.url.replace('https://lenscabin.com','')))
        pg.close()
    b.close()
