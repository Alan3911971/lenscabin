# -*- coding: utf-8 -*-
"""对页面上"当前没渲染出来"的按钮，按 CSS 选择器注入同结构探针元素实测高度。
这样圆角映射就不靠猜。
用法: _btnprobe.py             (对生产 URL 跑)
      _btnprobe.py --local     (对 _design 本地文件跑)
"""
import json, sys
from playwright.sync_api import sync_playwright

# page -> [css selector]
PROBES = {
    'after-sale': ['.tab-btn'],
    'products': ['.pagination button'],
    'product': ['.rv-helpful button', '.reviews-pager button'],
    'cart': ['.coupon-input button'],
    'addresses': ['.addr-card .actions button'],
    'order': ['.btn-outline', '.btn-primary'],
    'checkout': ['.place-order-btn'],
    'fission': ['.share-link button'],
    'member': ['.logout-btn'],
    'fission-member': ['.tab'],
    'shop': ['.filter-btn'],
    'discover': ['.cta-banner .btn'],
    'after-sale': ['.tab-btn'],
    'tryon': ['.ts-zoom-ctrl button', '.ts-card .try-btn'],
    'login': ['.login-btn'],
    'orders': ['.tab-btn'],
    'index': ['.product-actions .btn'],
}

JS = """(sel) => {
  // 把 ".a .b button" 解析成嵌套探针结构
  const parts = sel.trim().split(/\\s+/);
  let root = null, cur = null;
  for (const p of parts) {
    const m = p.match(/^([a-zA-Z]*)((?:(?:\\.|#)[A-Za-z0-9_-]+)*)$/);
    if (!m) return null;
    const tag = m[1] || 'div';
    let el = document.createElement(tag);
    const ids = p.match(/[.#][A-Za-z0-9_-]+/g) || [];
    for (const t of ids) {
      if (t[0] === '.') el.classList.add(t.slice(1));
      else el.id = t.slice(1);
    }
    if (!root) { root = el; } else { cur.appendChild(el); }
    cur = el;
  }
  cur.textContent = 'probe';
  const host = document.body;
  host.appendChild(root);
  const r = cur.getBoundingClientRect();
  const cs = getComputedStyle(cur);
  const out = {h: Math.round(r.height), w: Math.round(r.width),
               radius: cs.borderTopLeftRadius, fw: cs.fontWeight,
               bw: cs.borderTopWidth, fs: cs.fontSize, pad: cs.padding};
  root.remove();
  return out;
}"""


def radius_for(h):
    if h >= 42:
        return 14
    if h >= 38:
        return 12
    if h >= 34:
        return 11
    if h >= 30:
        return 10
    if h >= 26:
        return 9
    if h >= 22:
        return 7
    return None


def main():
    local = '--local' in sys.argv
    res = {}
    with sync_playwright() as pw:
        b = pw.chromium.launch()
        ctx = b.new_context(viewport={'width': 1280, 'height': 900})
        ctx.add_init_script(
            "localStorage.setItem('lenscabin_cart',JSON.stringify([{id:1,qty:2},{id:2,qty:3}]));"
            "localStorage.setItem('lenscabin_token','FAKE');"
            "localStorage.setItem('lenscabin_user',JSON.stringify({id:1,phone:'13800000000'}));")
        for page, sels in PROBES.items():
            url = ('file:///D:/workspace-java/lenscabin-platform/_design/%s.html' % page) if local \
                else ('https://lenscabin.com/%s.html' % page)
            pg = ctx.new_page()
            pg.goto(url, wait_until='load', timeout=45000)
            pg.wait_for_timeout(900)
            res[page] = {}
            for s in sels:
                try:
                    v = pg.evaluate(JS, s)
                except Exception as ex:
                    v = {'err': str(ex)[:80]}
                res[page][s] = v
            pg.close()
        b.close()
    print('%-14s %-32s %4s %-8s %-5s %-5s -> radius' % ('PAGE', 'SELECTOR', 'h', 'radius', 'fw', 'bw'))
    print('-' * 92)
    for page, d in res.items():
        for s, v in d.items():
            if 'err' in v:
                print('%-14s %-32s ERR %s' % (page, s, v['err']))
                continue
            r = radius_for(v['h'])
            print('%-14s %-32s %4d %-8s %-5s %-5s -> %s'
                  % (page, s, v['h'], v['radius'], v['fw'], v['bw'], r))
    json.dump(res, open('_btn_probe.json', 'w', encoding='utf-8'),
              ensure_ascii=False, indent=1)


if __name__ == '__main__':
    main()
