# -*- coding: utf-8 -*-
"""测量生产全站按钮元素的计算样式。
用法: _btnmeasure.py <tag>   -> 写出 _btn_<tag>.json
只在真实浏览器里量可视矩形 + 计算样式，不改任何东西。
"""
import json, sys
from playwright.sync_api import sync_playwright

PAGES = ['index', 'products', 'product', 'cart', 'checkout', 'orders', 'order',
         'member', 'login', 'addresses', 'profile', 'after-sale', 'tryon',
         'brand-story', 'discover', 'new-launch', 'fission', 'fission-member', 'shop']

JS = """() => {
  const out = [];
  const set = new Set();
  document.querySelectorAll('button, input[type=submit], input[type=button], .btn, [class*="btn"]').forEach(e => {
    const r = e.getBoundingClientRect();
    if (r.width < 4 || r.height < 4) return;          // 不可见/折叠
    const cs = getComputedStyle(e);
    const cls = (e.className && typeof e.className === 'string') ? e.className.trim() : '';
    const key = e.tagName.toLowerCase() + '|' + cls + '|' + Math.round(r.width) + 'x' + Math.round(r.height);
    if (set.has(key)) return;
    set.add(key);
    out.push({
      tag: e.tagName.toLowerCase(),
      cls: cls,
      id: e.id || '',
      txt: (e.textContent || '').trim().slice(0, 14),
      w: Math.round(r.width), h: Math.round(r.height),
      radius: cs.borderTopLeftRadius,
      radiusBR: cs.borderBottomRightRadius,
      fw: cs.fontWeight,
      fs: cs.fontSize,
      ls: cs.letterSpacing,
      bw: cs.borderTopWidth,
      bc: cs.borderTopColor,
      bg: cs.backgroundColor,
      color: cs.color,
      pad: cs.paddingTop + ' ' + cs.paddingRight + ' ' + cs.paddingBottom + ' ' + cs.paddingLeft,
      mar: cs.marginTop + ' ' + cs.marginRight + ' ' + cs.marginBottom + ' ' + cs.marginLeft,
      disp: cs.display,
      trans: cs.transitionDuration + '/' + cs.transitionProperty
    });
  });
  return out;
}"""


def main():
    tag = sys.argv[1] if len(sys.argv) > 1 else 'before'
    res = {}
    with sync_playwright() as pw:
        b = pw.chromium.launch()
        ctx = b.new_context(viewport={'width': 1280, 'height': 900})
        ctx.add_init_script(
            "localStorage.setItem('lenscabin_cart',JSON.stringify([{id:1,qty:2},{id:2,qty:3}]));"
            "localStorage.setItem('lenscabin_token','FAKE-TOKEN-FOR-MEASURE');"
            "localStorage.setItem('lenscabin_user',JSON.stringify({id:1,username:'measure',"
            "nickname:'测量',name:'测量',phone:'13800000000',mobile:'13800000000'}));")
        for n in PAGES:
            pg = ctx.new_page()
            try:
                pg.goto('https://lenscabin.com/%s.html' % n, wait_until='load', timeout=45000)
                pg.wait_for_timeout(1500)
                res[n] = {'url': pg.url.replace('https://lenscabin.com', ''),
                          'items': pg.evaluate(JS)}
            except Exception as ex:
                res[n] = {'url': 'ERR', 'items': [], 'err': str(ex)[:120]}
            pg.close()
        b.close()
    json.dump(res, open('_btn_%s.json' % tag, 'w', encoding='utf-8'),
              ensure_ascii=False, indent=1)
    tot = sum(len(v['items']) for v in res.values())
    print('written _btn_%s.json, %d 个按钮元素' % (tag, tot))
    for n in PAGES:
        v = res[n]
        print('  %-15s %-34s %d' % (n, v['url'][:34], len(v['items'])))


if __name__ == '__main__':
    main()
