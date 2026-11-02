# -*- coding: utf-8 -*-
"""AI 工作台全页面假数据普查（只读）。

判据：页面 innerText 命中「演示数据/示例数据/mock」等词，或出现典型写死数字
（¥1,286 / 45.2万 / 8,432 这类），或出现测试人名（张小明/李华/王芳…）。
不改任何东西。
"""
import os, re, json
from playwright.sync_api import sync_playwright

BASE = 'http://127.0.0.1:8090'
PAGES = [
    ('内容创作流水线', '/merchant/ai/pipeline'),
    ('营销管理tab', '/merchant/ai/pipeline?tab=marketing'),
    ('员工工作台', '/merchant/ai/workbench'),
    ('GEO监测', '/merchant/ai/monitor'),
    ('成员管理', '/merchant/ai/member'),
    ('自动化任务', '/merchant/ai/automation'),
    ('内容分发', '/merchant/ai/distribute'),
    ('AI配置', '/merchant/ai/config'),
    ('品牌引导', '/merchant/ai/brand/onboarding'),
    ('草稿待办', '/merchant/ai/draft-todo'),
    ('AI对话', '/merchant/ai/chat'),
    ('广告投放', '/merchant/ai/launch'),
    ('发布台账', '/merchant/ai/release'),
    ('GEO诊断', '/merchant/ai/geo'),
]

DEMO_WORDS = ['演示数据', '示例数据', '模拟数据', 'mock', 'Mock', '测试数据', '假数据', '占位']
FAKE_NUM = [r'¥\s?1,286', r'45\.2\s?万', r'8,432', r'3\.2%', r'↑\s?23\.1%', r'¥\s?2,000/天']
FAKE_NAME = ['张小明', '李华', '王芳', '玄晓东', '李翠华', '张三', '李四', '测试店长']

with sync_playwright() as p:
    b = p.chromium.launch(args=['--no-zygote', '--no-sandbox', '--disable-dev-shm-usage'])
    ctx = b.new_context(viewport={'width': 1500, 'height': 1000})
    pg = ctx.new_page()
    errs = []
    pg.on('pageerror', lambda e: errs.append(str(e)))

    pg.goto(BASE + '/merchant/login', wait_until='domcontentloaded')
    pg.fill('input[name=username]', 'sjdz')
    pg.fill('input[name=password]', 'admin321')
    pg.click('button[type=submit]')
    pg.wait_for_timeout(5000)

    # 坑 #181：先点侧边栏进普通页，避免大屏页抢回导航
    try:
        pg.evaluate("location.href='/merchant/dashboard'")
        pg.wait_for_timeout(2500)
    except Exception:
        pass

    report = []
    for name, path in PAGES:
        url = BASE + path + ('&' if '?' in path else '?') + '_t=' + str(int(os.times()[4] * 1000))
        try:
            pg.goto(url, wait_until='commit')
            pg.wait_for_timeout(5500)
            txt = pg.evaluate("document.body.innerText") or ''
        except Exception as e:
            report.append({'page': name, 'path': path, 'error': str(e)[:80]})
            continue
        hits = []
        for w in DEMO_WORDS:
            if w in txt:
                hits.append('词:' + w)
        for pat in FAKE_NUM:
            if re.search(pat, txt):
                hits.append('数字:' + pat)
        for n in FAKE_NAME:
            if n in txt:
                hits.append('人名:' + n)
        report.append({'page': name, 'path': path, 'url': pg.url,
                       'len': len(txt), 'hits': hits,
                       'head': txt.replace('\n', ' | ')[:160]})

    print(json.dumps(report, ensure_ascii=False, indent=1))
    print('PAGEERRORS:', errs[:5] if errs else 'none')
    b.close()
