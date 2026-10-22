# -*- coding: utf-8 -*-
"""首页完整版 Playwright 验证：本地文件 + 生产接口代理。
检查项：
  A 零 pageerror / 零 console error
  B 三组商品卡按新 .pcard 渲染，dataset 完整
  C 轮播：多 slide、圆点 <=> i、点击切换、active 同步
  D 统计条 data-stat 三档
  E 品牌墙 / 分类卡 / 公告条
  F 购物车角标可写
  G 移动端抽屉（375 宽）
"""
import sys, json, time
from playwright.sync_api import sync_playwright

URL = sys.argv[1] if len(sys.argv) > 1 else 'http://127.0.0.1:8899/index.html'
SHOT = 'D:/workspace-java/lenscabin-platform/_cmp_shots/3_新首页_%s.png'


def main():
    res = {'errors': [], 'console': [], 'checks': {}}
    with sync_playwright() as pw:
        b = pw.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
        # ── 桌面 ──
        pg = b.new_page(viewport={'width': 1440, 'height': 900})
        pg.on('pageerror', lambda e: res['errors'].append(str(e)))
        pg.on('console', lambda m: res['console'].append(m.type + ': ' + m.text)
              if m.type in ('error', 'warning') else None)
        pg.goto(URL, wait_until='domcontentloaded')
        pg.wait_for_timeout(6000)

        res['checks']['title'] = pg.title()
        # B 商品卡
        res['checks']['pcard'] = pg.evaluate("""() => {
          const ids = ['gridRecommend','gridNew','gridHot'];
          const r = {};
          ids.forEach(id => {
            const g = document.getElementById(id);
            const cards = g ? g.querySelectorAll('.pcard') : [];
            r[id] = {cards: cards.length,
                     oldCard: g ? g.querySelectorAll('.product-card').length : -1,
                     first: cards.length ? {
                        name: cards[0].querySelector('.pname')?.innerText || '',
                        price: cards[0].querySelector('.pprice .cur')?.innerText || '',
                        img: !!cards[0].querySelector('.pimg img')?.getAttribute('src'),
                        bAdd: (()=>{const b=cards[0].querySelector('.btn-add-cart');
                             return b?{di:b.dataset.id,dpi:b.dataset.price,dn:!!b.dataset.name,dim:!!b.dataset.image}:null})()
                     } : null};
          });
          return r;
        }""")
        # C 轮播
        res['checks']['hero'] = pg.evaluate("""() => {
          const slides = document.querySelectorAll('#heroSwiper .hero-slide');
          const dots = document.querySelectorAll('#heroDots i');
          const btns = document.querySelectorAll('#heroDots button');
          return {slides: slides.length, dots: dots.length, btns: btns.length,
                  activeSlide: document.querySelectorAll('#heroSwiper .hero-slide.active').length,
                  activeDot: document.querySelectorAll('#heroDots i.on').length,
                  src0: slides[0]?.querySelector('.hero-bg')?.getAttribute('src') || ''};
        }""")
        # 点击第 3 个圆点
        n = pg.evaluate("document.querySelectorAll('#heroDots i').length")
        if n >= 3:
            pg.click('#heroDots i:nth-child(3)')
            pg.wait_for_timeout(700)
            res['checks']['click3'] = pg.evaluate("""() => {
              const dots=[...document.querySelectorAll('#heroDots i')];
              const slides=[...document.querySelectorAll('#heroSwiper .hero-slide')];
              return {dotOn: dots.findIndex(d=>d.classList.contains('on')),
                      slideOn: slides.findIndex(s=>s.classList.contains('active'))};
            }""")
        # D 统计
        res['checks']['stats'] = pg.evaluate("""() => {
          const o = {};
          ['orders','members','products'].forEach(k=>{
            const e=document.querySelector('[data-stat="'+k+'"]');
            o[k]= e? e.innerText : null;
          });
          return o;
        }""")
        # E 品牌 / 分类 / 公告
        res['checks']['misc'] = pg.evaluate("""() => ({
          brands: document.querySelectorAll('#brandsScroll span').length,
          brandsDup: (()=>{const s=[...document.querySelectorAll('#brandsScroll span')].map(x=>x.innerText);
                      return s.length/2 === new Set(s).size}),
          cats: document.querySelectorAll('#categoriesGrid .ccard').length,
          catsOld: document.querySelectorAll('#categoriesGrid .category-card').length,
          catLabels: [...document.querySelectorAll('#categoriesGrid .clab')].map(x=>x.innerText),
          catCounts: [...document.querySelectorAll('#categoriesGrid .ccnt')].map(x=>x.innerText),
          reviews: document.querySelectorAll('.rgrid .rcard').length,
          reviewAv: document.querySelectorAll('.rgrid .rav').length,
          reviewTxt: (document.querySelector('.rgrid .rtxt')?.innerText || '').slice(0, 30),
          annText: document.getElementById('foAnnText')?.innerText || '',
          annVisible: (()=>{const a=document.getElementById('foAnnouncement');
             return a? getComputedStyle(a).display : 'none'})(),
          heroOv: document.querySelectorAll('#heroSwiper .ov').length,
          heroH2: document.querySelector('#heroSwiper .hero-slide.active h2')?.innerText || '',
          heroBtnO: (()=>{const b=document.querySelector('#heroSwiper .ov .btn-o');
             return b? {color: getComputedStyle(b).color, border: getComputedStyle(b).borderColor} : null})()
        })""")
        # F 购物车角标
        res['checks']['badge'] = pg.evaluate("""() => {
          const b=document.getElementById('cartBadge');
          return {text: b?.innerText, display: b? getComputedStyle(b).display : 'none'};
        }""")
        # 布局溢出
        res['checks']['overflow'] = pg.evaluate(
            "() => ({sw: document.documentElement.scrollWidth, cw: document.documentElement.clientWidth})")
        pg.screenshot(path=SHOT % '桌面', full_page=True)

        # ── 移动端 ──
        m = b.new_page(viewport={'width': 375, 'height': 812}, is_mobile=True,
                       has_touch=True, device_scale_factor=2)
        m.on('pageerror', lambda e: res['errors'].append('MOBILE ' + str(e)))
        m.goto(URL, wait_until='domcontentloaded')
        m.wait_for_timeout(5000)
        res['checks']['mobile'] = m.evaluate("""() => {
          const mb=document.getElementById('menuBtn');
          return {menuBtnDisplay: mb? getComputedStyle(mb).display : 'none',
                  sw: document.documentElement.scrollWidth,
                  cw: document.documentElement.clientWidth,
                  pcard: document.querySelectorAll('.pcard').length};
        }""")
        # 打开抽屉
        try:
            m.click('#menuBtn')
            m.wait_for_timeout(600)
            res['checks']['drawer'] = m.evaluate("""() => {
              const d=document.getElementById('drawer'), o=document.getElementById('overlay');
              return {drawerOpen: d? d.classList.contains('open'):false,
                      overlayOpen: o? o.classList.contains('open'):false,
                      tx: d? getComputedStyle(d).transform : ''};
            }""")
            m.click('#closeBtn')
            m.wait_for_timeout(500)
            res['checks']['drawerClosed'] = m.evaluate(
                "() => !document.getElementById('drawer').classList.contains('open')")
        except Exception as e:
            res['checks']['drawer'] = 'ERR ' + str(e)
        m.screenshot(path=SHOT % '移动', full_page=False)
        b.close()

    print(json.dumps(res, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
