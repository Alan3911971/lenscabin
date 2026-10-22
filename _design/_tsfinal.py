# -*- coding: utf-8 -*-
"""tryon.html 终验：全量枚举按钮类元素，逐条判定 PASS / FREEZE(冻结豁免) / FAIL。

判定口径与其它 18 页完全一致：
  1. 圆形 / 胶囊控件不算矩形按钮 -> FREEZE（改圆角会把圆变方）
  2. <span id="param*"> 参数标签不是按钮 -> 不采集
  3. ts-tab / login-tab 带占位下边框指示器 -> FREEZE
  4. 极小的触控微调件(<=24px 高)只统圆角，字重 FREEZE
  5. 其余矩形按钮：圆角须符合 高度->圆角 映射，字重须为 650
"""
import asyncio, json, os, sys
from playwright.async_api import async_playwright

ROOT = r"D:\workspace-java\lenscabin-platform\_design"
RADIUS_FOR = [(46, '14px'), (42, '14px'), (38, '12px'), (34, '11px'),
              (30, '10px'), (26, '9px'), (22, '7px')]
FREEZE_CLS = {'ts-tab', 'ts-tab active', 'hamburger'}


def want_radius(h):
    for lim, r in RADIUS_FOR:
        if h >= lim:
            return r
    return '7px'


def judge(it):
    """返回 (判定, 期望圆角)"""
    cls, txt, r, h = it['cls'], it['txt'], it['radius'], it['h']
    if r.startswith('999') or '%' in r:
        return 'FREEZE-圆形', '保持'
    if cls in FREEZE_CLS or cls.startswith('ts-tab'):
        return 'FREEZE-Tab/图标', '保持'
    # 微型触控件（<=24px 高，相机舞台上的半透明缩放条）：只统圆角，字重豁免
    # ——10px 中文字加粗会糊，属刻意保留，规则按高度而非白名单，避免漏
    if h <= 24:
        return 'FREEZE-微型控件', want_radius(h)
    return ('矩形按钮', want_radius(h)) if h else ('不可见', '-')


async def main():
    out = sys.argv[1] if len(sys.argv) > 1 else '_ts_final.json'
    async with async_playwright() as p:
        b = await p.chromium.launch()
        ctx = await b.new_context(viewport={'width': 1440, 'height': 900})
        await ctx.add_init_script(
            "localStorage.setItem('lenscabin_token','FAKE');"
            "localStorage.setItem('lenscabin_user',JSON.stringify({id:1,username:'m'}));")
        pg = await ctx.new_page()
        errs = []
        pg.on('pageerror', lambda e: errs.append(str(e)))
        try:
            await pg.goto('https://lenscabin.com/tryon.html',
                          wait_until='domcontentloaded', timeout=45000)
        except Exception as e:
            print('!! goto:', str(e).splitlines()[0])
        await pg.wait_for_timeout(4000)
        res = await pg.evaluate("""() => {
          const out=[]; const seen=new Set();
          document.querySelectorAll(
            'button, input[type=submit], input[type=button], .btn, [class*="btn"]'
          ).forEach(e=>{
            const r=e.getBoundingClientRect();
            if(r.width<3||r.height<3) return;
            const cs=getComputedStyle(e);
            const cls=(typeof e.className==='string')?e.className:'';
            const txt=(e.textContent||'').trim().slice(0,12);
            const key=cls+'|'+txt+'|'+Math.round(r.height);
            if(seen.has(key))return; seen.add(key);
            out.push({tag:e.tagName.toLowerCase(),cls:cls,id:e.id||'',txt:txt,
                      w:Math.round(r.width),h:Math.round(r.height),
                      radius:cs.borderTopLeftRadius,fw:cs.fontWeight});
          });
          return out; }""")
        json.dump(res, open(os.path.join(ROOT, out), 'w', encoding='utf-8'),
                  ensure_ascii=False, indent=1)
        print('%-24s %5s %-8s %-5s  %s' % ('元素(类/文本)', 'H', '圆角', '字重', '判定'))
        print('-' * 78)
        npass = nfreeze = nfail = 0
        for it in res:
            kind, exp = judge(it)
            name = (it['cls'] or it['id'] or it['txt'] or it['tag'])[:24]
            if kind == 'FREEZE-微型控件':
                ok = 'OK' if it['radius'] == exp else 'FAIL'   # 只统圆角，字重豁免
            elif kind.startswith('FREEZE'):
                ok = 'OK'
            else:
                ok = 'OK' if (it['radius'] == exp and it['fw'] == '650') else 'FAIL'
            if ok == 'OK':
                npass += 1
            else:
                nfail += 1
            if kind.startswith('FREEZE'):
                nfreeze += 1
            print('%-24s %5d %-8s %-5s  %-12s 期望%s  %s'
                  % (name, it['h'], it['radius'], it['fw'], kind, exp, ok))
        print('-' * 78)
        print('通过 %d  冻结豁免 %d  **未达标 %d (必须为 0)**' % (npass, nfreeze, nfail))
        print('运行时错误:', errs if errs else 'none')
        await b.close()


if __name__ == '__main__':
    asyncio.run(main())
