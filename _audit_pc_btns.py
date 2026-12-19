# -*- coding: utf-8 -*-
"""实测 PC 预览里每一类按钮/控件的计算样式，对照与小程序统一的规格表。"""
import asyncio, json, io, os
from playwright.async_api import async_playwright

PAGES = ['index', 'products', 'product', 'tryon', 'cart', 'checkout', 'orders',
         'member', 'login', 'order', 'addresses', 'profile', 'after-sale',
         'brand-story', 'discover', 'new-launch', 'fission',
         'fission-member']

# 规格表（与小程序统一）：选择器 -> (期望高度, 期望圆角, 期望字重)
# 只校验「外观细节」：圆角 / 字重 / 描边粗细。
# 高度不校验 —— 按钮尺寸沿用原布局（padding 撑高），改高度会撑动布局。
SPEC = [
    ('.btn',            '标准按钮',   None, 14, 650),
    ('.btn-s',          '小按钮',     None,  9, 650),
    ('.pact .ai',       '卡片次按钮', None, 11, 600),
    ('.pact .buy',      '卡片主按钮', None, 11, 600),
    ('.dopt',           '规格选项',   None, 11, None),
    ('.sg',             '分段项',     None,  8, None),
    ('.tshoot',         '拍照试戴',   None, 14, 650),
    ('.tcard .tb',      '试戴卡按钮', None,  9, 600),
    ('.pager i',        '分页',       None,  9, 600),
    ('.chip',           'chip',       None, 999, None),
    ('.tabbar a',       '文本 Tab',   None, None, None),
    ('.sfgroup .chip',  '门店筛选项', None, 999, None),
]
# 只查样式不查尺寸的（描边/圆角体系）
STYLE_ONLY = ['.hsbar', '.fsearch', '.fdrop', '.finp', '.radio', '.pay', '.mq',
              '.cqty', '.dqty', '.ccnt', '.ctags span', '.ck', '.step i']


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

        found = {}
        for name in PAGES:
            await pg.evaluate("go('%s')" % name)
            await pg.wait_for_timeout(250)
            for sel, label, eh, er, ew in SPEC:
                js = """(sel)=>{const els=[...document.querySelectorAll('#pg-%s '+sel)];
                    if(!els.length) return null;
                    const e=els[0], c=getComputedStyle(e);
                    return {n:els.length, h:Math.round(e.getBoundingClientRect().height),
                      r:c.borderTopLeftRadius, w:c.fontWeight, fs:c.fontSize,
                      bw:c.borderTopWidth, bc:c.borderTopColor};}""" % name
                v = await pg.evaluate(js, sel)
                if v:
                    key = label
                    found.setdefault(key, {'sel': sel, 'exp': (eh, er, ew), 'pages': [],
                                           'h': v['h'], 'r': v['r'], 'w': v['w'], 'fs': v['fs'],
                                           'bw': v['bw'], 'bc': v['bc']})
                    found[key]['pages'].append('%s×%d' % (name, v['n']))
            for sel in STYLE_ONLY:
                js = """(sel)=>{const e=document.querySelector('#pg-%s '+sel);
                    if(!e) return null; const c=getComputedStyle(e);
                    return {r:c.borderTopLeftRadius, bw:c.borderTopWidth, bc:c.borderTopColor};}""" % name
                v = await pg.evaluate(js, sel)
                if v:
                    found.setdefault(sel, {'sel': sel, 'exp': None, 'pages': [],
                                           'h': None, 'r': v['r'], 'w': None, 'fs': None,
                                           'bw': v['bw'], 'bc': v['bc']})
                    found[sel]['pages'].append(name)

        print('%-12s %-8s %-6s %-6s %-6s %-6s %-18s %s' %
              ('控件', '实测高', '期望高', '圆角', '期望', '字重', '描边', '出现页'))
        print('-' * 108)
        bad = []
        for k, v in found.items():
            eh, er, ew = v['exp'] if v['exp'] else (None, None, None)
            ok = True
            if eh and v['h'] != eh:
                ok = False
            if er is not None and v['r'] != '%dpx' % er:
                ok = False
            if ew and v['w'] != str(ew):
                ok = False
            if not ok:
                bad.append(k)
            print('%-12s %-8s %-6s %-6s %-6s %-6s %-18s %s %s' % (
                k, v['h'] or '-', eh or '-', v['r'], ('%dpx' % er) if er is not None else '-',
                v['w'] or '-', '%s %s' % (v['bw'], v['bc']), ','.join(v['pages'][:4]),
                '' if ok else '  <<< 不符'))
        print('-' * 108)
        print('不符合规格的控件:', bad if bad else '无')

        # 全站扫描：还有没有 50px 胶囊 / 1.5px 描边 的按钮类元素
        scan = await pg.evaluate("""()=>{
            const out=[];
            for(const pg of document.querySelectorAll('.browser')){
              for(const e of pg.querySelectorAll('a,button,div,i,span')){
                const c=getComputedStyle(e);
                if(c.cursor!=='pointer') continue;
                const r=c.borderTopLeftRadius;
                if(parseFloat(r)>=40 || c.borderTopWidth==='1.5px'){
                  out.push(e.className+' | r='+r+' bw='+c.borderTopWidth+' txt='+(e.textContent||'').trim().slice(0,14));
                }
              }
            }
            return out.slice(0,40);
        }""")
        print('\n残留胶囊(>=40px)或 1.5px 描边的可点元素:', len(scan))
        for s in scan:
            print('   ', s)
        await br.close()


asyncio.run(main())
