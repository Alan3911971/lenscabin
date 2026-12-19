# -*- coding: utf-8 -*-
"""诊断：视频号首页的 frame 结构与'发表视频'按钮位置"""
from playwright.sync_api import sync_playwright
import time

pw = sync_playwright().start()
ctx = pw.chromium.launch_persistent_context(
    user_data_dir='/opt/lenscabin-ai-publisher/profiles/video_account',
    executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
    headless=True,
    args=['--disable-blink-features=AutomationControlled', '--no-sandbox'],
)
page = ctx.pages[0] if ctx.pages else ctx.new_page()
page.goto('https://channels.weixin.qq.com/', timeout=30000)
time.sleep(10)
print('MAIN URL:', page.url)
print('FRAMES:', len(page.frames))
for i, f in enumerate(page.frames):
    print(f'  frame{i}: name={f.name!r} url={f.url[:80]}')
    try:
        btns = f.query_selector_all('text=发表视频')
        print(f'    buttons(text=发表视频): {len(btns)}')
        for b in btns[:3]:
            box = b.bounding_box()
            print(f'      box={box}')
    except Exception as e:
        print('    err', e)
# 找 iframe 元素
iframes = page.query_selector_all('iframe')
print('IFRAME ELEMENTS:', len(iframes))
for fr in iframes:
    try:
        src = fr.get_attribute('src')
        print('  iframe src:', (src or '')[:100])
    except Exception:
        pass
ctx.close()
pw.stop()
