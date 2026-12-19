# -*- coding: utf-8 -*-
"""截取按钮特写，用于目视确认统一后的细节。"""
import asyncio, os
from playwright.async_api import async_playwright

SHOTS = [
    ('index', '.hacts', 'btn_hero'),
    ('products', '.pcard', 'btn_card'),
    ('product', '.dacts', 'btn_detail'),
    ('orders', '.ofoot', 'btn_order'),
    ('tryon', '.tpbody', 'btn_tryon'),
    ('tryon', '.tfilter', 'btn_chip'),
    ('cart', '.summary', 'btn_cart'),
    ('discover', '.dgrid', 'btn_story'),
    ('fission', '.fkacts', 'btn_fission'),
    ('fission-member', '.zgrid2', 'btn_zone'),
]
OUT = '_pc_prod'


async def main():
    url = 'file:///' + os.path.abspath('_pc_site_preview.html').replace('\\', '/')
    async with async_playwright() as p:
        br = await p.chromium.launch()
        pg = await br.new_page(viewport={'width': 1440, 'height': 900})

        async def block(route):
            u = route.request.url
            if u.startswith('file:') or 'lenscabin.com' in u or u.startswith('data:'):
                await route.continue_()
            else:
                await route.abort()
        await pg.route('**/*', block)
        await pg.goto(url, wait_until='domcontentloaded')
        await pg.wait_for_timeout(800)
        ims = []
        for page, sel, name in SHOTS:
            await pg.evaluate("go('%s')" % page)
            await pg.wait_for_timeout(400)
            el = await pg.query_selector('#pg-%s %s' % (page, sel))
            if not el:
                print('miss', name)
                continue
            await el.scroll_into_view_if_needed()
            await pg.wait_for_timeout(200)
            f = '%s/_b_%s.png' % (OUT, name)
            await el.screenshot(path=f)
            ims.append((name, f))
            print('ok', name)
        try:
            from PIL import Image, ImageDraw
            pics = [(n, Image.open(f)) for n, f in ims]
            W = max(i.width for _, i in pics) + 200
            H = sum(i.height + 24 for _, i in pics) + 20
            cv = Image.new('RGB', (W, H), (250, 249, 247))
            d = ImageDraw.Draw(cv)
            y = 10
            for n, i in pics:
                d.text((8, y + 4), n, fill=(26, 26, 26))
                cv.paste(i, (150, y))
                y += i.height + 24
            cv.save('%s/_b_all.png' % OUT)
            print('overview', cv.size)
        except Exception as e:
            print('pillow skip', e)
        await br.close()


asyncio.run(main())
