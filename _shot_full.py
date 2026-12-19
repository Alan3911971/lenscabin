# -*- coding: utf-8 -*-
from playwright.sync_api import sync_playwright
import pathlib
url = pathlib.Path('_miniapp_redesign_preview.html').resolve().as_uri()
with sync_playwright() as p:
    b = p.chromium.launch()
    pg = b.new_page(viewport={'width': 1400, 'height': 1600}, device_scale_factor=2)
    pg.goto(url)
    # 切到试戴页看底部 tab 是否出现
    pg.wait_for_timeout(400)
    # 截取整个手机框
    phone = pg.query_selector('.phone')
    phone.screenshot(path='_shot_full_phone.png')
    # 再单独截底部 tabbar 区域（手机框底部 120px）
    box = phone.bounding_box()
    print('phone box:', box)
    b.close()
print('done')
