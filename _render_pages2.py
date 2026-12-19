# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright
import pathlib
here = pathlib.Path('.').resolve()
url = 'file://' + str(here / '_miniapp_redesign_preview.html')
pages = ['index','products','tryon','cart','user',
         'detail','order','orders','order-detail','address','favorite','refund','trecord','scan',
         'login','member','points','coupon','wallet','recharge',
         'help','cs','fission','zhiyu','kiosk']
with sync_playwright() as p:
    b = p.chromium.launch()
    pg = b.new_page(viewport={'width':1400,'height':900}, device_scale_factor=2)
    pg.goto(url)
    pg.wait_for_timeout(1000)
    print('typeof show =', pg.evaluate("()=>typeof show"))
    # 只截手机框：隐藏页头/页面目录/右侧说明区，避免它们被算进 .phone 的截图区域
    pg.add_style_tag(content="header,.notes,.tabs,.navlabel{display:none!important}.wrap{padding:0!important}.cols{gap:0!important}.phone{position:static!important}")
    # 展开内部滚动容器，让整页（含 tabbar）都能被元素截图完整捕获
    pg.add_style_tag(content=".screen{height:auto!important;max-height:none!important;overflow:visible!important;min-height:0!important}.pg{min-height:0!important;padding-bottom:20px!important}.bbar{position:static!important}")
    for name in pages:
        cur = pg.evaluate("(n)=>{show(n); var e=document.querySelector('.pg.on'); return e?e.id:'none'}", name)
        pg.wait_for_timeout(600)
        pg.evaluate("()=>{var s=document.getElementById('screen'); if(s) s.scrollTop=0}")
        pg.wait_for_timeout(200)
        pg.locator('.phone').screenshot(path='_shot_%s.png' % name)
        failed = pg.evaluate("()=>{let n=0;document.querySelectorAll('.phone img').forEach(i=>{if(i.complete&&i.naturalWidth===0)n++});return n}")
        print(name, '-> active', cur, '| broken img:', failed)
    b.close()
print('done')
