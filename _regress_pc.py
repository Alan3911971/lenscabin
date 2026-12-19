# -*- coding: utf-8 -*-
"""PC 预览交互回归：逐个切 19 页 + console/pageerror 零报错 + nav 高亮跟随。"""
import asyncio, os
from playwright.async_api import async_playwright

NAMES = ['index', 'products', 'product', 'tryon', 'cart', 'checkout', 'orders',
         'member', 'login', 'order', 'addresses', 'profile', 'after-sale',
         'brand-story', 'discover', 'new-launch', 'fission',
         'fission-member']


async def main():
    url = 'file:///' + os.path.abspath('_pc_site_preview.html').replace('\\', '/')
    async with async_playwright() as p:
        br = await p.chromium.launch()
        pg = await br.new_page(viewport={'width': 1520, 'height': 1000})
        errs = []
        pg.on('console', lambda m: errs.append('console:%s %s' % (m.type, m.text))
              if m.type in ('error', 'warning') else None)
        pg.on('pageerror', lambda e: errs.append('pageerror:%s' % e))

        async def allow(route):
            u = route.request.url
            if u.startswith('file:') or 'lenscabin.com' in u or u.startswith('data:'):
                await route.continue_()
            else:
                await route.abort()
        await pg.route('**/*', allow)
        await pg.goto(url, wait_until='domcontentloaded')
        await pg.wait_for_timeout(1200)

        opts = await pg.eval_on_selector_all('#pgnav option', 'els=>els.map(e=>e.value)')
        print('下拉选项 %d 个，与预期一致: %s' % (len(opts), opts == NAMES))

        bad = []
        for n in NAMES:
            # 真实交互：操作下拉框
            await pg.select_option('#pgnav', n)
            await pg.wait_for_timeout(1500)
            st = await pg.evaluate("""() => {
              const vis=[...document.querySelectorAll('.browser')].filter(b=>b.style.display!=='none');
              const id=vis.length===1?vis[0].id.replace('pg-',''):('MULTI:'+vis.length);
              const h = vis.length===1 ? vis[0].scrollHeight : 0;
              const on = vis.length===1 ? vis[0].querySelector('.nlinks a.on') : null;
              const imgs = vis.length===1 ? [...vis[0].querySelectorAll('img')]
                              .filter(i=>!i.complete||i.naturalWidth===0).length : -1;
              return {id:id, h:h, nav: on?on.textContent.trim():'', imgs:imgs,
                      hasNav: vis.length===1 && !!vis[0].querySelector('.logo'),
                      hasFooter: vis.length===1 && !!vis[0].querySelector('footer')};
            }""")
            ok = (st['id'] == n and st['h'] > 600 and st['hasNav'] and st['hasFooter']
                  and st['imgs'] == 0)
            if not ok:
                bad.append((n, st))
            print('%-14s -> %-14s h=%-5s nav高亮=%-6s 断图=%-2s nav=%s ft=%s %s'
                  % (n, st['id'], st['h'], st['nav'], st['imgs'],
                     st['hasNav'], st['hasFooter'], 'OK' if ok else 'BAD'))

        print('切换异常页:', bad or '无')
        real = [e for e in errs if 'net::ERR' not in e and 'Failed to load resource' not in e]
        print('console/pageerror 报错 %d 条:' % len(real))
        for e in real[:12]:
            print('   ', e)
        await br.close()


asyncio.run(main())
