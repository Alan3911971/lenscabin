# -*- coding: utf-8 -*-
"""验证静态预览页渲染结果（修复后版本）。"""
import sys
from playwright.sync_api import sync_playwright

sys.stdout.reconfigure(encoding='utf-8')

CHROME = r"C:\Users\Administrator\.agent-browser\browsers\chrome-154.0.8037.92\chrome.exe"
URL = "file:///D:/workspace-java/lenscabin-platform/_preview_member.html"

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=CHROME, headless=True, args=["--no-sandbox"])
    pg = b.new_context(viewport={'width': 1600, 'height': 1100}).new_page()
    errs = []
    pg.on('pageerror', lambda e: errs.append(str(e)[:200]))
    pg.goto(URL, wait_until='networkidle')
    pg.wait_for_timeout(2500)

    dom = pg.content()
    real = ['店长张', '王店长', '张验光', '李导购', '导购小王', '门店管理员']
    print('命中真实员工 =', [x for x in real if x in dom])
    print('假人「张运营」残留 =', '张运营' in dom)
    print('页面报错 =', errs)
    body = pg.inner_text('body').replace('\n', ' | ')
    print('正文片段 =', body[:500])
    print('统计条 =', [x for x in body.split(' | ') if '成员' in x or '在职' in x or '微信' in x][:6])
    pg.screenshot(path='_preview_member.png', full_page=True)
    print('截图 _preview_member.png 已生成')
    b.close()
    print('PREVIEW_VERIFY_DONE')
