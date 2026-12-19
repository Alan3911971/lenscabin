# -*- coding: utf-8 -*-
"""预览：把「去演示数据」后的模板主内容区替换进生产页（保留 layout 样式）并截图对比。

只读：不改 jar、不改库、不重启。替换只发生在这个浏览器上下文里。
"""
import re, os, sys
from playwright.sync_api import sync_playwright

BASE = 'http://127.0.0.1:8090'
OUT = '/opt/lenscabin/_verify_shots'
os.makedirs(OUT, exist_ok=True)

MARKER = '<div style="flex:1;background:var(--bg);padding:20px;'

TARGETS = [
    # name, path, 文件, 期望消失的假数据, 期望出现的新文案
    ('automation', '/merchant/ai/automation', '/tmp/auto_new.html',
     ['每日生成近视镜内容', '每周公众号文章发布', '每日抖音视频发布', '演示数据', '切到演示数据'],
     ['正在加载自动化任务', '正在加载执行记录']),
    ('config', '/merchant/ai/config', '/tmp/cfg_new.html',
     ['TR90 轻量近视镜', 'UV400 偏光太阳镜', '儿童防控镜片', '通用选题大纲', '演示数据'],
     ['正在加载商品数据', '正在加载提示词模板']),
]


def frag_of(path):
    src = open(path, encoding='utf-8').read()
    start = src.index(MARKER)
    depth = 0
    for m in re.finditer(r'<div\b|</div>', src[start:]):
        if m.group(0) == '</div>':
            depth -= 1
            if depth == 0:
                return src[start:start + m.end()]
        else:
            depth += 1
    raise RuntimeError('unbalanced div in ' + path)


with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-zygote', '--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1500, 'height': 1100})
    pg = ctx.new_page()
    errs = []
    pg.on('pageerror', lambda e: errs.append(str(e)))

    pg.goto(BASE + '/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]', 'sjdz')
    pg.fill('input[name=password]', 'admin321')
    pg.click('button[type=submit]')
    pg.wait_for_timeout(5000)

    for name, path, f, gone, want in TARGETS:
        frag = frag_of(f)
        print('== %s frag=%d' % (name, len(frag)))
        pg.goto(BASE + path + '?_t=' + str(os.getpid()), wait_until='commit')
        pg.wait_for_timeout(6000)
        pg.screenshot(path=OUT + '/%s_before.png' % name, full_page=True)
        before = pg.evaluate('document.body.innerText')

        ok = pg.evaluate("""(f) => {
            var el = document.querySelector('div[style*="flex:1;background:var(--bg)"]');
            if (!el) return 'no-container';
            el.outerHTML = f;
            return 'replaced';
        }""", frag)
        print('  replace:', ok)
        pg.wait_for_timeout(1200)
        pg.screenshot(path=OUT + '/%s_after.png' % name, full_page=True)
        after = pg.evaluate('document.body.innerText')

        for kw in gone:
            print(('  [FAIL] 仍存在: ' if kw in after else '  [ok] 已消失: ') + kw)
        for kw in want:
            print(('  [OK] 出现: ' if kw in after else '  [MISS] 缺: ') + kw)
        print('  before len=%d after len=%d' % (len(before), len(after)))

    print('JS ERRORS:', errs[:5] if errs else 'none')
    b.close()
