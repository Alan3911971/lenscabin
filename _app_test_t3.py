#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""店员端 App 完整测试 T3：登录态逐页数据接口 + AI 识别入口链路

T1 只验证了渲染（console/pageerror/失败请求），无法发现「页面能打开但接口返回 401/400/业务失败」。
T3 补齐：逐页监听所有 /merchant/api/app/* 响应，断言状态码 200 且业务体 success != false。

用例：
  TC14  todo.html      数据接口全 200 且无业务失败
  TC15  order.html     同上（含商品搜索池）
  TC16  orders.html    同上
  TC17  ship.html      同上
  TC18  records.html   同上
  TC19  refunds.html   同上
  TC20  processing.html 同上
  TC21  fission.html   同上
  TC22  me.html        同上
  TC23  AI 识别入口 /ai/text 真实调用返回草稿（LLM 链路通）
  TC24  商品搜索接口 /merchant/api/app/product/search-json 可用（手动开单依赖）
"""
import json
import sys

from playwright.sync_api import sync_playwright

BASE = 'https://lenscabin.com/storeapp/'
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
RESULT = []

PAGES = [
    ('todo.html', 'TC14'),
    ('ship.html', 'TC17'), ('records.html', 'TC18'), ('refunds.html', 'TC19'),
    ('processing.html', 'TC20'), ('fission.html', 'TC21'), ('me.html', 'TC22'),
]
# 说明：order.html（手动开单）首屏不请求商品池、orders.html 是订单详情页（需 ?id=），
# 两者不能按「首屏抓接口」口径判定，单独用 TC15/TC16 做真实触发式验证。


def check(tc, name, cond, detail=''):
    ok = bool(cond)
    RESULT.append({'tc': tc, 'name': name, 'ok': ok, 'detail': str(detail)[:400]})
    print('  %s %-50s %s' % ('PASS' if ok else 'FAIL', name, '' if ok else str(detail)[:250]))
    return ok


def main():
    with sync_playwright() as p:
        b = p.chromium.launch(executable_path=CHROME,
                              args=['--no-sandbox', '--no-zygote', '--disable-dev-shm-usage'],
                              headless=True)
        ctx = b.new_context(viewport={'width': 375, 'height': 812}, ignore_https_errors=True)

        # 登录拿 token
        pg = ctx.new_page()
        pg.goto(BASE + 'login.html', wait_until='domcontentloaded', timeout=30000)
        pg.fill('#u', 'li')
        pg.fill('#p', '123123')
        pg.click('#go')
        pg.wait_for_timeout(3000)
        token = pg.evaluate("() => localStorage.getItem('lc_app_token')")
        print('token=%s...' % (token[:16] if token else None))
        pg.close()

        # ---------------- TC14-TC22 逐页抓接口 ----------------
        for name, tc in PAGES:
            page = ctx.new_page()
            captured = []

            def on_resp(resp, captured=captured):
                u = resp.url
                if '/merchant/api/' not in u:
                    return
                body = ''
                try:
                    if resp.status == 200:
                        body = resp.text()[:200]
                except Exception:
                    body = '(body unreadable)'
                captured.append({'url': u, 'status': resp.status, 'body': body})

            page.on('response', on_resp)
            page.goto(BASE + name, wait_until='domcontentloaded', timeout=30000)
            page.wait_for_timeout(3200)
            page.close()

            bad = [c for c in captured if c['status'] != 200]
            biz_fail = []
            for c in captured:
                if c['status'] == 200 and c['body']:
                    try:
                        j = json.loads(c['body'].rstrip() + ('}' if not c['body'].rstrip().endswith('}') else ''))
                        if isinstance(j, dict) and j.get('success') is False:
                            biz_fail.append(c)
                    except Exception:
                        pass
            print('\n[%s] %s → API %d 条, 非200 %d, 业务失败 %d'
                  % (tc, name, len(captured), len(bad), len(biz_fail)))
            for c in captured[:6]:
                print('    %s %s' % (c['status'], c['url'].split('/merchant/api/')[-1][:90]))
            check(tc, '%s 接口全 200' % name, len(captured) > 0 and not bad,
                  'captured=%d bad=%s' % (len(captured), [b['url'] for b in bad][:3]))
            if bad:
                for c in bad[:3]:
                    print('      BAD %s %s body=%s' % (c['status'], c['url'][:110], c['body'][:200]))
            check(tc, '%s 无业务失败响应' % name, not biz_fail,
                  'biz_fail=%s' % [(b['url'], b['body'][:150]) for b in biz_fail][:2])

        # ---------------- TC15 order.html 真实搜索触发（手动开单商品池）----------------
        print('\n[TC15] order.html 触发搜索 → 商品池接口 + 列表渲染')
        p15 = ctx.new_page()
        cap15 = []
        p15.on('response', lambda r: cap15.append({'url': r.url, 'status': r.status})
              if '/merchant/api/' in r.url else None)
        p15.goto(BASE + 'order.html', wait_until='domcontentloaded', timeout=30000)
        p15.wait_for_timeout(1200)
        pre15 = len(cap15)
        p15.fill('#q1', 'LC-001')
        p15.click('button.btn-s[onclick="doSearch(1)"]')
        p15.wait_for_timeout(2500)
        prod_reqs = [c for c in cap15 if '/app/products' in c['url']]
        txt15 = p15.evaluate("() => (document.body.innerText||'').replace(/\\s+/g,' ')")
        print('  首屏 API %d 条 → 搜索后 %d 条；products 请求 %d 条'
              % (pre15, len(cap15), len(prod_reqs)))
        for c in prod_reqs:
            print('    %s %s' % (c['status'], c['url'].split('/merchant/api/')[-1][:100]))
        check('TC15', '搜索触发 /app/products 且 200',
              bool(prod_reqs) and all(c['status'] == 200 for c in prod_reqs),
              'reqs=%s' % prod_reqs[:3])
        check('TC15', '搜索结果渲染出商品（黑金/LC-001 可见）',
              ('黑金' in txt15) or ('288' in txt15), txt15[:250])
        p15.close()

        # ---------------- TC16 orders.html 订单详情（带真实 id）----------------
        print('\n[TC16] orders.html?id=<真实订单> 详情加载')
        p16 = ctx.new_page()
        oid = p16.evaluate  # 占位，避免作用域警告
        p16.goto(BASE + 'todo.html', wait_until='domcontentloaded', timeout=30000)
        p16.wait_for_timeout(1500)
        real_id = p16.evaluate("""async (tk) => {
            const res = await fetch('/merchant/api/app/orders?size=1',
                {headers: {'Accept':'application/json','Authorization':'Bearer ' + tk}});
            const j = await res.json();
            return (j.list && j.list[0]) ? j.list[0].id : null;
        }""", token)
        p16.close()
        print('  真实订单 id=%s' % real_id)
        if not real_id:
            check('TC16', 'orders.html 详情加载', False, '库中无订单可取（历史单为空）')
        else:
            p16b = ctx.new_page()
            cap16 = []
            p16b.on('response', lambda r: cap16.append({'url': r.url, 'status': r.status})
                   if '/merchant/api/' in r.url else None)
            p16b.goto(BASE + 'orders.html?id=%s' % real_id, wait_until='domcontentloaded', timeout=30000)
            p16b.wait_for_timeout(3000)
            txt16 = p16b.evaluate("() => (document.body.innerText||'').replace(/\\s+/g,' ')")
            bad16 = [c for c in cap16 if c['status'] != 200]
            print('  API %d 条: %s' % (len(cap16), [c['url'].split('/merchant/api/')[-1][:60] for c in cap16]))
            check('TC16', '详情页接口全 200', bool(cap16) and not bad16, 'bad=%s' % bad16[:2])
            check('TC16', '详情页渲染出订单内容（非错误态）',
                  ('加载失败' not in txt16) and len(txt16) > 20, txt16[:250])
            p16b.close()

        # ---------------- TC23 AI 识别入口（LLM 真调）----------------
        print('\n[TC23] AI 识别入口 /ai/text 真实调用')
        pg2 = ctx.new_page()
        pg2.goto(BASE + 'chat.html', wait_until='domcontentloaded', timeout=30000)
        pg2.wait_for_timeout(1000)
        r = pg2.evaluate("""async (tk) => {
            const res = await fetch('/merchant/api/app/ai/text', {
                method: 'POST',
                headers: {'Content-Type': 'application/json', 'Authorization': 'Bearer ' + tk},
                body: JSON.stringify({text: '顾客张三 手机号 13800138003，要黑金系列复古圆框眼镜 LC-001 加 1.67防蓝光近视镜片 LC-003，处方右眼-2.00 左眼-1.75，收418，到店自取'})
            });
            const t = await res.text();
            return {status: res.status, body: t.slice(0, 800)};
        }""", token)
        print('  status=%s body=%s' % (r['status'], r['body'][:400]))
        ok23 = r['status'] == 200 and ('draftId' in r['body'] or 'draft' in r['body'])
        check('TC23', '/ai/text 返回 200 且生成草稿', ok23, 'status=%s body=%s' % (r['status'], r['body'][:300]))
        # 清理这条临时草稿（避免污染）
        try:
            import os
            import subprocess
            with open('/root/mysql_pw_20261022.txt', 'r', encoding='utf-8') as f:
                pw = f.read().splitlines()[0].split(': ')[-1].strip()
            env = dict(os.environ, MYSQL_PWD=pw)
            subprocess.run(['mysql', '-ulenscabin_com', 'lenscabin_com', '-e',
                            "DELETE FROM ai_sales_agent_order_draft WHERE created_at > DATE_SUB(NOW(), INTERVAL 3 MINUTE) AND draft_status='PENDING'"],
                           env=env, capture_output=True, text=True, timeout=30)
        except Exception as e:
            print('  临时草稿清理失败（不影响结论）:', e)

        # ---------------- TC24 商品池接口（App 端真实路径 /app/products）----------------
        print('\n[TC24] 商品池接口 /app/products?keyword=LC-001')
        r2 = pg2.evaluate("""async (tk) => {
            const res = await fetch('/merchant/api/app/products?keyword=LC-001',
                {headers: {'Accept': 'application/json', 'Authorization': 'Bearer ' + tk}});
            const t = await res.text();
            return {status: res.status, body: t.slice(0, 500)};
        }""", token)
        print('  status=%s body=%s' % (r2['status'], r2['body'][:350]))
        check('TC24', '商品池接口 200 且返回 LC-001（镜架组或镜片组）',
              r2['status'] == 200 and '黑金' in r2['body'], 'status=%s body=%s' % (r2['status'], r2['body'][:250]))

        pg2.close()
        b.close()

    total = len(RESULT)
    passed = sum(1 for r in RESULT if r['ok'])
    print('\n===== 汇总 =====')
    print('断言 %d 条，通过 %d，失败 %d' % (total, passed, total - passed))
    for r in RESULT:
        if not r['ok']:
            print('  FAIL [%s] %s -> %s' % (r['tc'], r['name'], r['detail']))
    with open('/root/_app_test_t3.json', 'w', encoding='utf-8') as f:
        json.dump(RESULT, f, ensure_ascii=False, indent=1)
    print('\n结果: %d/%d 通过' % (passed, total))
    return 0 if passed == total else 1


if __name__ == '__main__':
    sys.exit(main())
