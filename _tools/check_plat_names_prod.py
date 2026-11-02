# -*- coding: utf-8 -*-
"""核实 Agent 营销管理页平台卡片的真实渲染名字（是否有乱码/错名）。

只读脚本：登录 -> 打开 pipeline?tab=marketing -> 抓 #platGrid 每张卡的名字。
不改任何数据，不改模板。
"""
from playwright.sync_api import sync_playwright
import os

BASE = 'http://127.0.0.1:8090'

with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-zygote', '--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1600, 'height': 1200})
    pg = ctx.new_page()
    errs = []
    pg.on('pageerror', lambda e: errs.append('PAGEERROR: ' + str(e)))

    pg.goto(BASE + '/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]', 'sjdz')
    pg.fill('input[name=password]', 'admin321')
    pg.click('button[type=submit]')
    pg.wait_for_timeout(5000)
    print('login ->', pg.url)

    # 坑 #181：登录落地是大屏页，先点侧边栏进普通页再 goto
    try:
        pg.evaluate("location.href='/merchant/dashboard'")
        pg.wait_for_timeout(3000)
    except Exception as e:
        print('nav warn', e)

    pg.goto(BASE + '/merchant/ai/pipeline?tab=marketing&_t=' + str(int(os.times()[4] * 1000)),
            wait_until='commit')
    pg.wait_for_timeout(7000)
    print('url ->', pg.url)

    title = pg.evaluate("(document.getElementById('platTitle')||{}).textContent || ''")
    print('PLAT_TITLE:', title)

    names = pg.evaluate("""() => {
        var box = document.getElementById('platGrid');
        if (!box) return ['<no #platGrid>'];
        var out = [];
        var cards = box.children;
        for (var i = 0; i < cards.length; i++) {
            var c = cards[i];
            var nm = '';
            var ds = c.querySelectorAll('div');
            if (ds.length > 1) nm = ds[1].textContent.trim();
            out.push(nm + ' || ' + c.textContent.replace(/\\s+/g, ' ').trim().slice(0, 60));
        }
        return out;
    }""")
    print('CARDS:', len(names))
    for n in names:
        print('  ', n)

    # 同时抓一遍平台账号绑定页（真实绑定页）的平台名
    pg.goto(BASE + '/merchant/platform-accounts?_t=' + str(int(os.times()[4] * 1000)),
            wait_until='commit')
    pg.wait_for_timeout(5000)
    print('bind url ->', pg.url)
    txt = pg.evaluate("document.body.innerText")
    import re
    # 找可疑：非常见平台名
    known = ['抖音', '快手', '视频号', '哔哩哔哩', '西瓜视频', '梨视频', '头条号', '百家号', '企鹅号',
             '大鱼号', '网易号', '搜狐号', '微信公众号', '简书', '知乎', 'CSDN', '掘金', 'SegmentFault',
             '开源中国', '小红书', '微博', '豆瓣', '贴吧', '淘宝直播', '京东直播', '唯品会', '得物',
             '闲鱼', '大众点评', '美团', '陌陌', 'Soul', 'QQ空间', '企业微信', '钉钉', '飞书']
    hits = [k for k in known if k in txt]
    print('BIND_KNOWN_HITS:', len(hits))
    print('BIND_TEXT_HEAD:', txt.replace('\n', ' | ')[:600])
    print('ERRORS:', errs[:5] if errs else 'none')
    b.close()
