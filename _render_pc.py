# -*- coding: utf-8 -*-
"""渲染 _pc_site_preview.html 全部页面，统计断图，出截图。"""
import asyncio, os, sys, json

ROOT = os.path.dirname(os.path.abspath(__file__))
HTML = os.path.join(ROOT, '_pc_site_preview.html')
OUT = os.path.join(ROOT, '_pc_prod')
NAMES = ['index', 'products', 'product', 'tryon', 'cart', 'checkout', 'orders',
         'member', 'login', 'order', 'addresses', 'profile', 'after-sale',
         'brand-story', 'discover', 'new-launch', 'fission',
         'fission-member']


async def main():
    from playwright.async_api import async_playwright
    async with async_playwright() as p:
        br = await p.chromium.launch(args=['--no-sandbox'])
        pg = await br.new_page(viewport={'width': 1520, 'height': 1000})

        async def allow(route):
            u = route.request.url
            if u.startswith('file:') or 'lenscabin.com' in u or u.startswith('data:'):
                await route.continue_()
            else:
                await route.abort()
        await pg.route('**/*', allow)

        await pg.goto('file:///' + HTML.replace('\\', '/'), wait_until='load', timeout=40000)
        await pg.wait_for_timeout(2500)

        report = {}
        for n in NAMES:
            await pg.evaluate("go('%s')" % n)
            await pg.wait_for_timeout(1300)
            info = await pg.evaluate("""() => {
              const box = document.getElementById('pg-%s');
              const imgs = [...box.querySelectorAll('img')];
              const broken = imgs.filter(i => !i.complete || i.naturalWidth === 0)
                                 .map(i => i.getAttribute('src'));
              return {h: box.scrollHeight, imgs: imgs.length,
                      broken: broken, text: box.innerText.length};
            }""" % n)
            await pg.locator('#pg-%s' % n).screenshot(path=os.path.join(OUT, '_p_%s.png' % n))
            report[n] = info
            print('%-10s h=%-6s imgs=%-3s broken=%-2s text=%-5s %s'
                  % (n, info['h'], info['imgs'], len(info['broken']), info['text'],
                     ('MISSING:' + ','.join(info['broken'][:3])) if info['broken'] else 'OK'))
        await br.close()
        io = __import__('io')
        io.open(os.path.join(OUT, '_preview_report.json'), 'w', encoding='utf-8').write(
            json.dumps(report, ensure_ascii=False, indent=1))


asyncio.run(main())
