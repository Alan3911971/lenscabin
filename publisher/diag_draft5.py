# -*- coding: utf-8 -*-
"""验证：点击草稿缩略图 img → 是否打开发稿页"""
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
page.goto('https://channels.weixin.qq.com/', timeout=30000)
time.sleep(5)
page.locator('text=内容管理').first.click(timeout=8000)
time.sleep(3)
page.evaluate("""() => {
    function walk(root, depth) {
        if (!root || depth > 14) return false;
        let nodes = root.querySelectorAll ? root.querySelectorAll('*') : [];
        for (let i = 0; i < nodes.length; i++) {
            let el = nodes[i];
            let t = (el.innerText || '').trim();
            if (t === '草稿箱' && el.offsetParent !== null && el.children.length <= 2) {
                let r = el.getBoundingClientRect();
                el.dispatchEvent(new MouseEvent('click', {bubbles: true, clientX: r.x + r.width/2, clientY: r.y + r.height/2}));
                return true;
            }
            if (el.shadowRoot && walk(el.shadowRoot, depth + 1)) return true;
        }
        return false;
    }
    return walk(document, 0);
}""")
time.sleep(4)
# 点击第一个 post-draft-item 的缩略图 img
clicked = page.evaluate("""() => {
    function walk(root, depth) {
        if (!root || depth > 14) return false;
        let nodes = root.querySelectorAll ? root.querySelectorAll('*') : [];
        for (let i = 0; i < nodes.length; i++) {
            let el = nodes[i];
            let cls = (el.className || '').toString();
            if (cls.indexOf('post-draft-item') >= 0 && el.offsetParent !== null) {
                let img = el.querySelector('img');
                if (img) {
                    let r = img.getBoundingClientRect();
                    img.dispatchEvent(new MouseEvent('click', {bubbles: true, clientX: r.x + r.width/2, clientY: r.y + r.height/2}));
                    return true;
                }
                let r2 = el.getBoundingClientRect();
                el.dispatchEvent(new MouseEvent('click', {bubbles: true, clientX: r2.x + 50, clientY: r2.y + r2.height/2}));
                return true;
            }
            if (el.shadowRoot && walk(el.shadowRoot, depth + 1)) return true;
        }
        return false;
    }
    return walk(document, 0);
}""")
print('CLICKED_IMG:', clicked)
time.sleep(8)
print('URL:', page.url)
page.screenshot(path='/opt/lenscabin/uploads/ai/qr/draft_diag6.png')
ctx.close()
pw.stop()
