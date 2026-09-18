# -*- coding: utf-8 -*-
"""诊断8：dump 草稿卡片外层 HTML + 数据属性 + 网络"""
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
html = page.evaluate("""() => {
    function walk(root, depth) {
        if (!root || depth > 14) return null;
        let nodes = root.querySelectorAll ? root.querySelectorAll('*') : [];
        for (let i = 0; i < nodes.length; i++) {
            let el = nodes[i];
            let cls = (el.className || '').toString();
            if (cls.indexOf('post-draft-item') >= 0 && el.offsetParent !== null) {
                let p = el.parentElement;
                return (p ? p.outerHTML : el.outerHTML).slice(0, 2500);
            }
        }
        for (let j = 0; j < nodes.length; j++) {
            let r = walk(nodes[j].shadowRoot, depth + 1);
            if (r) return r;
        }
        return null;
    }
    return walk(document, 0);
}""")
print('CARD_HTML:', html)
ids = page.evaluate("""() => {
    let out = [];
    function walk(root, depth) {
        if (!root || depth > 14) return;
        let nodes = root.querySelectorAll ? root.querySelectorAll('*') : [];
        for (let i = 0; i < nodes.length; i++) {
            let el = nodes[i];
            let a = el.attributes || [];
            for (let j = 0; j < a.length; j++) {
                let n = a[j].name, v = a[j].value || '';
                if ((n === 'id' || n.indexOf('data') === 0) && v && (v.indexOf('draft') >= 0 || v.indexOf('post') >= 0 || /\\d{8,}/.test(v))) {
                    out.push(n + '=' + v.slice(0, 100));
                }
            }
        }
        for (let j = 0; j < nodes.length; j++) {
            if (nodes[j].shadowRoot) walk(nodes[j].shadowRoot, depth + 1);
        }
    }
    walk(document, 0);
    return [...new Set(out)].slice(0, 40);
}""")
print('IDS:', json.dumps(ids, ensure_ascii=False))
reqs = page.evaluate("""() => {
    let out = [];
    if (window.performance && performance.getEntriesByType) {
        out = performance.getEntriesByType('resource').map(r => r.name).filter(n => n.indexOf('draft') >= 0 || n.indexOf('findervideo') >= 0 || n.indexOf('post') >= 0);
    }
    return out.slice(0, 12);
}""")
print('REQS:', json.dumps(reqs, ensure_ascii=False))
ctx.close()
pw.stop()
