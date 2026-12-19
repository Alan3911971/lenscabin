# -*- coding: utf-8 -*-
"""视口截图（非 full_page），避开 position:sticky 在整页拼接中的绘制假象。"""
import sys
from playwright.sync_api import sync_playwright

URL = sys.argv[1] if len(sys.argv) > 1 else 'http://127.0.0.1:8899/index.html'
OUT = 'D:/workspace-java/lenscabin-platform/_cmp_shots/4_首屏_%s.png'

SPOTS = [
    ('首屏', 0),
    ('商品区', 900),
    ('商品区2', 1600),
    ('评价区', 3400),
    ('底部', 4300),
]


def main():
    with sync_playwright() as pw:
        b = pw.chromium.launch(args=['--no-sandbox'])
        p = b.new_page(viewport={'width': 1440, 'height': 900})
        p.goto(URL, wait_until='domcontentloaded')
        p.wait_for_timeout(6000)
        for name, y in SPOTS:
            p.evaluate('window.scrollTo(0,%d)' % y)
            p.wait_for_timeout(900)
            p.screenshot(path=OUT % name, full_page=False)
            print('shot', name, y)
        # 商品卡实测尺寸
        r = p.evaluate("""() => {
          const c = document.querySelector('.pcard');
          if (!c) return null;
          const img = c.querySelector('.pimg img');
          const ib = img.getBoundingClientRect();
          const pb = c.querySelector('.pimg').getBoundingClientRect();
          const btn = c.querySelector('.btn-add-cart').getBoundingClientRect();
          const ai = c.querySelector('.pact .ai').getBoundingClientRect();
          return {card:[Math.round(c.getBoundingClientRect().width),Math.round(c.getBoundingClientRect().height)],
                  pimg:[Math.round(pb.width),Math.round(pb.height)],
                  img:[Math.round(ib.width),Math.round(ib.height)],
                  fit: getComputedStyle(img).objectFit,
                  buy:[Math.round(btn.width),Math.round(btn.height)],
                  ai:[Math.round(ai.width),Math.round(ai.height)],
                  radius: getComputedStyle(c).borderRadius,
                  buyRadius: getComputedStyle(c.querySelector('.btn-add-cart')).borderRadius};
        }""")
        print('商品卡:', r)
        b.close()


if __name__ == '__main__':
    main()
