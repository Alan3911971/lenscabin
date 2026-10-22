# -*- coding: utf-8 -*-
"""Playwright 渲染 PC 站线上页面，输出全页截图。"""
import asyncio, sys, os

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '_pc_prod')
BASE = 'https://lenscabin.com/'

PAGES = [
    ('index', ''),
    ('products', 'products.html'),
    ('product', 'product.html?id=229'),
    ('cart', 'cart.html'),
    ('checkout', 'checkout.html'),
    ('orders', 'orders.html'),
    ('member', 'member.html'),
    ('login', 'login.html'),
    ('tryon', 'tryon.html'),
    ('discover', 'discover.html'),
    ('shop', 'shop.html'),
    ('brand-story', 'brand-story.html'),
]


async def main(names=None):
    from playwright.async_api import async_playwright
    async with async_playwright() as p:
        br = await p.chromium.launch(args=['--no-sandbox'])
        ctx = await br.new_context(viewport={'width': 1440, 'height': 900},
                                   device_scale_factor=1)
        pg = await ctx.new_page()

        async def block(route):
            u = route.request.url
            if 'lenscabin.com' in u or u.startswith('data:'):
                await route.continue_()
            else:
                await route.abort()

        await pg.route('**/*', block)
        for item in PAGES:
            name, path = item
            if names and name not in names:
                continue
            url = BASE + path
            try:
                await pg.goto(url, wait_until='domcontentloaded', timeout=45000)
                await pg.wait_for_timeout(2500)
                h = await pg.evaluate('document.documentElement.scrollHeight')
                n = await pg.evaluate("document.querySelectorAll('section,div').length")
                await pg.screenshot(path=os.path.join(OUT, '_s_%s.png' % name),
                                    full_page=True)
                print('%-12s h=%-6s nodes=%-5s OK' % (name, h, n))
            except Exception as e:
                print('%-12s FAIL %s' % (name, str(e)[:120]))
        await br.close()


if __name__ == '__main__':
    asyncio.run(main(sys.argv[1:] or None))
