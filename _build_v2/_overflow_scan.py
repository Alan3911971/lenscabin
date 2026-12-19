# -*- coding: utf-8 -*-
"""定位移动视口下的横向溢出元素：找出 scrollWidth 超过视口的元素。"""
import sys
from playwright.sync_api import sync_playwright

URL = sys.argv[1] if len(sys.argv) > 1 else 'http://127.0.0.1:8899/index.html'


def main():
    with sync_playwright() as pw:
        b = pw.chromium.launch(args=['--no-sandbox'])
        p = b.new_page(viewport={'width': 375, 'height': 812}, is_mobile=True, has_touch=True)
        p.goto(URL, wait_until='domcontentloaded')
        p.wait_for_timeout(6000)
        out = p.evaluate("""() => {
          const vw = document.documentElement.clientWidth;
          const bad = [];
          document.querySelectorAll('*').forEach(el => {
            const r = el.getBoundingClientRect();
            if (r.right > vw + 1 || r.left < -1) {
              bad.push({
                tag: el.tagName.toLowerCase(),
                cls: (el.className && typeof el.className === 'string') ? el.className.slice(0, 60) : '',
                id: el.id || '',
                left: Math.round(r.left), right: Math.round(r.right),
                w: Math.round(r.width),
                over: Math.round(r.right - vw)
              });
            }
          });
          return {vw, sw: document.documentElement.scrollWidth, count: bad.length, bad: bad.slice(0, 40)};
        }""")
        print('viewport', out['vw'], 'scrollWidth', out['sw'], '溢出元素', out['count'])
        for x in out['bad']:
            print('  %-8s w=%-5d right=%-5d over=%-5d cls=%s id=%s'
                  % (x['tag'], x['w'], x['right'], x['over'], x['cls'], x['id']))
        b.close()


if __name__ == '__main__':
    main()
