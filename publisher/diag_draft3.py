# -*- coding: utf-8 -*-
"""诊断3：打开草稿后发表按钮结构"""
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
# 点草稿箱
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
# 打开第一条草稿（时间文本）
opened = page.evaluate("""() => {
    function clickCard(el) {
        let cur = el;
        for (let i = 0; i < 6 && cur; i++) {
            let cls = (cur.className || '').toString();
            if (cls.indexOf('item') >= 0 || cls.indexOf('card') >= 0 || cls.indexOf('row') >= 0 || cls.indexOf('post') >= 0) {
                let r = cur.getBoundingClientRect();
                if (r.width > 100 && r.height > 40) {
                    cur.dispatchEvent(new MouseEvent('click', {bubbles: true, clientX: r.x + r.width/2, clientY: r.y + r.height/2}));
                    return true;
                }
            }
            cur = cur.parentElement;
        }
        return false;
    }
    function walk(root, depth) {
        if (!root || depth > 14) return false;
        let nodes = root.querySelectorAll ? root.querySelectorAll('*') : [];
        for (let i = 0; i < nodes.length; i++) {
            let el = nodes[i];
            let t = (el.innerText || '').trim();
            if (t.indexOf('202') >= 0 && t.indexOf('年') >= 0 && t.length < 30 && el.children.length === 0 && el.offsetParent !== null) {
                if (clickCard(el)) return true;
            }
        }
        for (let j = 0; j < nodes.length; j++) {
            if (nodes[j].shadowRoot && walk(nodes[j].shadowRoot, depth + 1)) return true;
        }
        return false;
    }
    return walk(document, 0);
}""")
print('OPENED:', opened)
time.sleep(8)
print('URL:', page.url)
page.screenshot(path='/opt/lenscabin/uploads/ai/qr/draft_diag5.png')
# dump 所有按钮文本
btns = page.evaluate("""() => {
    let out = [];
    function walk(root, depth) {
        if (!root || depth > 14) return;
        let nodes = root.querySelectorAll ? root.querySelectorAll('button, [class*=btn]') : [];
        for (let i = 0; i < nodes.length; i++) {
            let el = nodes[i];
            let t = (el.innerText || '').trim();
            if (t && t.length < 30 && el.offsetParent !== null) out.push(t);
        }
        for (let j = 0; j < nodes.length; j++) {
            if (nodes[j].shadowRoot) walk(nodes[j].shadowRoot, depth + 1);
        }
    }
    walk(document, 0);
    return out;
}""")
print('BTNS:', btns)
ctx.close()
pw.stop()
