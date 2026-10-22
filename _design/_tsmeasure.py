# -*- coding: utf-8 -*-
"""tryon.html 专项体检：把候选按钮的实际高度 / 圆角 / 字重 / 内联 style 原文全量导出。

用途：判断某个 4px 圆角的元素到底是不是按钮、按 高度->圆角 映射该给多少。
"""
import asyncio, json, os, sys
from playwright.async_api import async_playwright

ROOT = r"D:\workspace-java\lenscabin-platform\_design"
OUT = os.path.join(ROOT, sys.argv[1] if len(sys.argv) > 1 else '_ts_cand.json')

# 候选：所有带 border-radius:4px 的规则 / 类名 / id，外加已改过的对照组
SEL = [
    '.ts-strip-wear',          # 1341 疑似按钮
    '.ts-detail-img',          # 1017 容器，对照
    '#paramGender', '#paramAge', '#paramType',   # 1748-1750 span 标签，对照
    '.option-btn',             # 静态 + JS 动态
    '.ts-card .try-btn',
    '.ts-zoom-ctrl button',
]

JS = """(sels) => {
  const out = [];
  const seen = new Set();
  sels.forEach(sel => {
    document.querySelectorAll(sel).forEach(e => {
      const r = e.getBoundingClientRect();
      const cs = getComputedStyle(e);
      const cls = (e.className && typeof e.className === 'string') ? e.className : '';
      const key = sel + '|' + cls + '|' + (e.textContent||'').trim().slice(0,10);
      if (seen.has(key)) return;
      seen.add(key);
      out.push({
        sel: sel, tag: e.tagName.toLowerCase(), cls: cls,
        id: e.id || '', txt: (e.textContent||'').trim().slice(0,14),
        w: Math.round(r.width), h: Math.round(r.height),
        visible: !!(r.width > 2 && r.height > 2),
        radius: cs.borderTopLeftRadius, fw: cs.fontWeight,
        bg: cs.backgroundColor, bw: cs.borderTopWidth,
        inline: e.getAttribute('style') || ''
      });
    });
  });
  return out;
}"""


async def main():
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
        res = await pg.evaluate(JS, SEL)
        json.dump(res, open(OUT, 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
        print('%-22s %-28s %5s %5s %8s %5s' % ('SEL', 'CLS/ID', 'H', 'W', 'RADIUS', 'FW'))
        print('-' * 84)
        for it in res:
            name = it['cls'] or it['id'] or it['tag']
            print('%-22s %-28s %5s %5s %8s %5s%s'
                  % (it['sel'][:22], name[:28], it['h'], it['w'],
                     it['radius'], it['fw'], '' if it['visible'] else '  (不可见)'))
        print('--- pageerror:', errs if errs else 'none')
        await b.close()


if __name__ == '__main__':
    asyncio.run(main())
