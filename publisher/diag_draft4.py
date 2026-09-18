# -*- coding: utf-8 -*-
"""诊断4：草稿卡片 DOM 结构"""
import sys
import json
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
# dump 草稿卡片区域结构
info = page.evaluate("""() => {
    function findDraftArea(root, depth) {
        if (!root || depth > 14) return null;
        let nodes = root.querySelectorAll ? root.querySelectorAll('*') : [];
        for (let i = 0; i < nodes.length; i++) {
            let el = nodes[i];
            let t = (el.innerText || '').trim();
            if (t.indexOf('2026年') >= 0 && t.length < 30 && el.children.length === 0 && el.offsetParent !== null) {
                // 向上找卡片
                let cur = el;
                for (let j = 0; j < 8 && cur; j++) {
                    let cls = (cur.className || '').toString();
                    if (cls.indexOf('item') >= 0 || cls.indexOf('card') >= 0 || cls.indexOf('row') >= 0) {
                        let r = cur.getBoundingClientRect();
                        if (r.width > 200 && r.height > 60) {
                            return {
                                tag: cur.tagName,
                                cls: cls.slice(0, 100),
                                rect: [Math.round(r.x), Math.round(r.y), Math.round(r.width), Math.round(r.height)],
                                imgs: [...cur.querySelectorAll('img')].map(i => ({src: (i.src||'').slice(0,80), w: i.width, h: i.height})),
                                links: [...cur.querySelectorAll('a')].map(a => ({href: (a.href||'').slice(0,120), txt: (a.innerText||'').trim().slice(0,20)})),
                                btns: [...cur.querySelectorAll('button')].map(b => (b.innerText||'').trim().slice(0,20)),
                                html: cur.outerHTML.slice(0, 600)
                            };
                        }
                    }
                    cur = cur.parentElement;
                }
            }
        }
        for (let j = 0; j < nodes.length; j++) {
            let r = findDraftArea(nodes[j].shadowRoot, depth + 1);
            if (r) return r;
        }
        return null;
    }
    return findDraftArea(document, 0);
}""")
print('DRAFT_STRUCT:', json.dumps(info, ensure_ascii=False)[:1500] if info else 'NOT_FOUND')
ctx.close()
pw.stop()
