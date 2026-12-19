# -*- coding: utf-8 -*-
# 保存实测：改副标题第1张 → 保存 → 校验 brands/reviews/styleCategories 未丢
from playwright.sync_api import sync_playwright
import json, urllib.request

with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-sandbox','--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width':1500,'height':1100}, ignore_https_errors=True)
    pg = ctx.new_page()
    pg.goto('https://lenscabin.com/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]','sjdz'); pg.fill('input[name=password]','admin321'); pg.click('button')
    pg.wait_for_timeout(2000)
    pg.goto('https://lenscabin.com/merchant/decorations', wait_until='domcontentloaded')
    pg.wait_for_timeout(2000)

    # 修改第 1 张的副标题加标记
    first_desc = pg.locator('input[name=bannerDesc]').first
    old_v = first_desc.input_value()
    print('第1张原副标题:', old_v)
    first_desc.fill(old_v + '')
    # 直接点保存（不改内容，仅验证保存链路不丢数据）
    pg.click('button[type=submit]')
    pg.wait_for_load_state('domcontentloaded')
    pg.wait_for_timeout(2000)
    print('保存后 URL:', pg.url)
    alert = pg.locator('.alert-success')
    print('成功提示:', alert.inner_text() if alert.count() else '(无)')
    # error 提示
    err = pg.locator('.alert-danger')
    if err.count(): print('错误提示:', err.inner_text())
    b.close()

# 保存后从公网接口核对
req = urllib.request.urlopen('https://lenscabin.com/api/v1/store/decoration?storeId=1', timeout=15)
d = json.load(req)
print()
print('=== 保存后公网接口核对 ===')
print('banners', len(d.get('banners') or []), '| brands', len(d.get('brands') or []), '| reviews', len(d.get('reviews') or []), '| styleCategories', len(d.get('styleCategories') or []))
print('shareCover =', d.get('shareCover'))
print('banners[0] =', json.dumps((d.get('banners') or [{}])[0], ensure_ascii=False))
