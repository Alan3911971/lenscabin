# -*- coding: utf-8 -*-
"""部署后真实页面验证（不改 DOM，只读渲染结果）。

用途：确认五个 AI 页面在生产上真的不再展示任何演示/假数据，
     且真实数据（GEO 指标、真实成员、真实公众号配置）正常渲染。
"""
import os
import json
import urllib.request
from playwright.sync_api import sync_playwright

BASE = 'http://127.0.0.1:8090'
OUT = '/opt/lenscabin/_verify_shots'
os.makedirs(OUT, exist_ok=True)

# name, path, 不应出现的假数据, 应出现的真实内容（任一命中算过）
CHECK = [
    ('launch', '/merchant/ai/launch',
     ['¥1,286', '45.2万', '近视镜种草计划 A', '儿童镜开学季推广', '太阳镜夏季营销'],
     ['未接入', '接入条件']),
    ('monitor', '/merchant/ai/monitor',
     ['切换到演示数据', '演示数据（非真实业务数据）', '大众网', '搜狐网', '28.4万', '2.9%'],
     ['GEO', '提及率']),
    ('member', '/merchant/ai/member',
     ['张运营', '李内容', '王验光师', 'Alan', 'wx9f2c1b3a4d5e6f708'],
     ['成员']),
    ('automation', '/merchant/ai/automation',
     ['每日生成近视镜内容', '每周公众号文章发布', '每日抖音视频发布', '切换到演示数据'],
     ['自动化']),
    ('config', '/merchant/ai/config',
     ['TR90', 'UV400', '儿童防控镜片', '通用选题大纲', '切换到演示数据'],
     ['配置']),
]


def api_get(path, cookies):
    req = urllib.request.Request(BASE + path)
    req.add_header('Cookie', cookies)
    req.add_header('Accept', 'application/json')
    with urllib.request.urlopen(req, timeout=20) as r:
        return json.loads(r.read().decode('utf-8'))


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

    cookies = '; '.join('%s=%s' % (c['name'], c['value']) for c in ctx.cookies())

    fails = 0
    for name, path, bad, want in CHECK:
        url = BASE + path
        pg.goto(url, wait_until='commit')
        pg.wait_for_timeout(6000)
        if 'fullscreen' in pg.url:                       # 坑 #181：大屏页抢导航
            pg.goto(url, wait_until='commit')
            pg.wait_for_timeout(6000)
        txt = pg.evaluate('document.body.innerText') or ''
        pg.screenshot(path='%s/live_%s.png' % (OUT, name), full_page=True)
        print('== %s  url_ok=%s  len=%d' % (name, path in pg.url, len(txt)))
        for kw in bad:
            if kw in txt:
                fails += 1
                print('   [FAIL] 假数据仍在: ' + kw)
        hit = [w for w in want if w in txt]
        if not hit:
            fails += 1
            print('   [FAIL] 真实内容缺失，期望含: ' + '/'.join(want))
        else:
            print('   [ok] 真实内容: ' + '/'.join(hit))

    # 接口层再验一次真实字段
    try:
        j = api_get('/merchant/api/ai/member', cookies)
        d = j.get('data') or j
        print('== api/member  storeName=%r  wx=%s' % (
            d.get('storeName'),
            {k: (str(v)[:6] + '…' if k in ('appId', 'secret') else v) for k, v in (d.get('wx') or {}).items()}
        ))
    except Exception as e:
        print('== api/member 请求失败:', e)
        fails += 1

    try:
        j = api_get('/merchant/api/ai/config', cookies)
        d = j.get('data') or j
        print('== api/config  products=%d prompts=%d' % (
            len(d.get('products') or []), len(d.get('prompts') or [])))
    except Exception as e:
        print('== api/config 请求失败:', e)

    print('JS ERRORS:', errs[:5] if errs else 'none')
    print('RESULT:', 'ALL PASS' if fails == 0 else ('FAIL x%d' % fails))
    b.close()
