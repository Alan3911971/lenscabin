# -*- coding: utf-8 -*-
"""诊断：视频号草稿箱结构 + 草稿是否存在"""
import sys
sys.path.insert(0, '/opt/lenscabin-ai-publisher')
from playwright.sync_api import sync_playwright
import time

pw = sync_playwright().start()
ctx = pw.chromium.launch_persistent_context(
    user_data_dir='/opt/lenscabin-ai-publisher/profiles/video_account',
    executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
    headless=True, viewport={'width': 1440, 'height': 900},
    args=['--disable-blink-features=AutomationControlled', '--no-sandbox'])
page = ctx.pages[0] if ctx.pages else ctx.new_page()
page.goto('https://channels.weixin.qq.com/platform/post/list', timeout=30000)
time.sleep(8)
page.screenshot(path='/opt/lenscabin/uploads/ai/qr/draft_diag1.png')
print('URL:', page.url)
# 找草稿箱相关文本（穿透 shadow）
def find_texts(root, depth=0):
    out = []
    if not root or depth > 14:
        return out
    try:
        els = root.query_selector_all('*')
    except Exception:
        return out
    for el in els:
        try:
            t = (el.inner_text() or '').strip()
            if t and len(t) < 30:
                out.append(t)
        except Exception:
            pass
        try:
            sr = el.evaluate_handle('e => e.shadowRoot')
            if sr:
                inner = sr.as_element()
                if inner:
                    out.extend(find_texts(inner, depth + 1))
        except Exception:
            pass
    return out

texts = find_texts(page)
# 找含"草稿"或"已发表"的文本
hits = [t for t in texts if ('草稿' in t or '发表' in t or '视频' in t)]
print('HITS:', hits[:20])
# 尝试点草稿箱
try:
    btn = page.locator('text=草稿箱').first
    print('DRAFT_TAB count:', page.locator('text=草稿箱').count())
    try:
        btn.click(timeout=5000)
        print('CLICKED')
    except Exception as e:
        print('CLICK_ERR:', str(e)[:100])
    time.sleep(4)
except Exception as e:
    print('LOC_ERR:', str(e)[:100])
page.screenshot(path='/opt/lenscabin/uploads/ai/qr/draft_diag2.png')
# 草稿列表文本
body = page.inner_text('body') if page.locator('body').count() else ''
idx = body.find('草稿')
print('BODY_AROUND_DRAFT:', body[max(0, idx-100):idx+300] if idx >= 0 else 'NO_DRAFT_TEXT')
print('BODY_LEN:', len(body))
ctx.close()
pw.stop()
