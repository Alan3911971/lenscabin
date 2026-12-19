#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""LensCabin 后台完整测试（2026-10-27）
覆盖：merchant 8090 (admin/admin123) + admin 8089 (sjdz/admin321)
手法：真实 Chromium（生产 DISPLAY=:55）+ 登录态 BFS 遍历 + console/pageerror/5xx 采集 + API 探活
输出：/tmp/lc_test/report.json + /tmp/lc_test/summary.txt + 异常页截图
"""
import json, os, re, sys, time

BASE = 'https://lenscabin.com'
OUT = '/tmp/lc_test_saas'
os.makedirs(OUT + '/shots', exist_ok=True)

SITES = [
    # (label, base, prefix, user, pwd, max_pages)
    # admin(8089) 的真入口是 saas.lenscabin.com —— lenscabin.com/admin/** 是 404，别打错门
    ('admin', 'https://saas.lenscabin.com', '/admin', 'saas_admin', 'admin123', 200),
]

ERR_MARKS = ('Whitelabel Error', 'Internal Server Error', 'NullPointerException',
             'org.springframework', 'Exception:', '系统异常', '页面不存在', 'TemplateInputException')

report = {'ts': time.strftime('%Y-%m-%d %H:%M:%S'), 'sites': {}, 'api': {}, 'notes': []}


def log(*a):
    print(*a, flush=True)


def run_site(p, label, base, prefix, user, pwd, max_pages):
    global BASE
    BASE = base
    b = p.chromium.launch(headless=False, args=[
        '--no-sandbox', '--no-zygote', '--disable-dev-shm-usage', '--disable-gpu',
        '--host-resolver-rules=MAP lenscabin.com 127.0.0.1, MAP saas.lenscabin.com 127.0.0.1',
    ])
    ctx = b.new_context(ignore_https_errors=True, viewport={'width': 1440, 'height': 900},
                        user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/131.0 Safari/537.36')
    page = ctx.new_page()

    # ---- 登录 ----
    login = {'ok': False}
    try:
        page.goto(BASE + prefix + '/login', wait_until='domcontentloaded', timeout=30000)
        if page.query_selector('input[name=username]'):
            page.fill('input[name=username]', user)
            page.fill('input[name=password]', pwd)
            try:
                with page.expect_navigation(timeout=25000):
                    page.eval_on_selector('form', 'f => f.submit()')
            except Exception:
                page.wait_for_timeout(3000)
        login['ok'] = bool(page.query_selector('input[name=username]')) is False
        login['url'] = page.url
        login['title'] = page.title()
    except Exception as e:
        login['error'] = str(e)[:200]
    log(f'[{label}] login ok={login["ok"]} url={login.get("url")}')
    report['sites'][label] = {'login': login, 'pages': [], 'stats': {}}
    if not login['ok']:
        log(f'[{label}] 登录失败，跳过页面遍历')
        ctx.close(); b.close(); return

    # ---- 种子：侧边栏/首页所有内链 ----
    def collect_links(pg):
        try:
            hrefs = pg.eval_on_selector_all('a[href]', 'els => els.map(e => e.getAttribute("href"))')
        except Exception:
            return []
        out = []
        for h in hrefs:
            if not h or h.startswith('#') or h.startswith('javascript'):
                continue
            if h.startswith(BASE):
                h = h[len(BASE):]
            if not h.startswith('/'):
                continue
            if h.startswith(prefix + '/'):
                path = h[len(prefix):]
            elif h == prefix:
                path = '/'
            else:
                continue
            path = path.split('#')[0]
            if path and path not in out:
                out.append(path)
        return out

    seeds = []
    # 已知路由清单（10-23 扫描）作为补充种子
    try:
        rt = json.load(open('/tmp/lc_test/_routes.json', encoding='utf-8'))
        listkey = 'merchant' if label == 'merchant' else 'admin'
        for r in rt.get(listkey, []):
            if r.startswith('api/') or '/api/' in r or r.startswith('static/'):
                continue
            if r.startswith('admin.') or r.endswith('.css') or r.endswith('.js'):
                continue
            seeds.append('/' + r)
    except Exception as e:
        report['notes'].append(f'{label} routes.json 读取失败: {e}')
    for s in collect_links(page):
        if s not in seeds:
            seeds.append(s)

    console, perr, resp5 = [], [], []
    page.on('console', lambda m: console.append(m.text) if m.type == 'error' else None)
    page.on('pageerror', lambda e: perr.append(str(e)))
    page.on('response', lambda r: resp5.append(f'{r.status} {r.url[:120]}') if r.status >= 500 else None)

    visited, queue, rows = set(), list(seeds), []
    while queue and len(visited) < max_pages:
        path = queue.pop(0)
        if path in visited or path.startswith('/logout'):
            continue
        visited.add(path)
        console.clear(); perr.clear(); resp5.clear()
        url = BASE + prefix + path
        rec = {'path': path}
        try:
            r = page.goto(url, wait_until='domcontentloaded', timeout=25000)
            rec['status'] = r.status if r else None
            page.wait_for_timeout(600)
            rec['title'] = page.title()
            try:
                body = page.inner_text('body')
            except Exception:
                body = ''
            rec['textlen'] = len(body.strip())
            rec['marks'] = [m for m in ERR_MARKS if m in body]
            rec['console'] = console[:4]
            rec['pageerror'] = perr[:3]
            rec['http5xx'] = resp5[:4]
            # 列表页行数（用于识别"渲染了但没数据"）
            try:
                rec['rows'] = page.eval_on_selector_all('table tbody tr', 'e => e.length')
            except Exception:
                rec['rows'] = None
            bad = (rec['status'] or 0) >= 500 or rec['pageerror'] or rec['marks']
            if bad:
                fn = f'{OUT}/shots/{label}_{re.sub(r"[^A-Za-z0-9]+", "_", path)[:60]}.png'
                try:
                    page.screenshot(path=fn)
                    rec['shot'] = fn
                except Exception:
                    pass
            # 发现新链接（只扩一层，控制规模）
            for lk in collect_links(page):
                if lk not in visited and lk not in queue:
                    queue.append(lk)
        except Exception as e:
            rec['error'] = str(e)[:160]
        rows.append(rec)
        log(f'[{label}] {rec.get("status")} {path} t={rec.get("textlen")} '
            f'{"BAD" if (rec.get("pageerror") or rec.get("marks") or (rec.get("status") or 0) >= 500) else ""}')
        time.sleep(0.15)

    # ---- API 探活 ----
    api_rows = []
    try:
        rt = json.load(open('/tmp/lc_test/_routes.json', encoding='utf-8'))
        listkey = 'merchant' if label == 'merchant' else 'admin'
        apis = [r for r in rt.get(listkey, []) if r.startswith('api/') or '/api/' in r]
    except Exception:
        apis = []
    apis = apis[:70]
    for a in apis:
        u = BASE + prefix + '/' + a.lstrip('/')
        try:
            rr = ctx.request.get(u, timeout=20000, headers={'Accept': 'application/json'})
            body = rr.text()[:300]
            api_rows.append({'path': a, 'status': rr.status,
                             'ct': (rr.headers.get('content-type') or '')[:40],
                             'head': body[:160]})
        except Exception as e:
            api_rows.append({'path': a, 'status': None, 'error': str(e)[:120]})
    log(f'[{label}] api probed {len(api_rows)}')

    # ---- 统计 ----
    st = {'total': len(rows), 'ok': 0, 'http5xx': 0, 'http4xx': 0, 'pageerror': 0,
          'marks': 0, 'blank': 0, 'goto_error': 0, 'post_only': 0}
    for r in rows:
        s = r.get('status') or 0
        if s >= 500: st['http5xx'] += 1
        elif s == 405: st['post_only'] += 1
        elif s >= 400: st['http4xx'] += 1
        elif s == 200 and r.get('textlen', 0) < 80: st['blank'] += 1
        elif s == 200: st['ok'] += 1
        if r.get('pageerror'): st['pageerror'] += 1
        if r.get('marks'): st['marks'] += 1
        if r.get('error'): st['goto_error'] += 1
    report['sites'][label]['pages'] = rows
    report['sites'][label]['stats'] = st
    report['api'][label] = api_rows
    log(f'[{label}] STATS {json.dumps(st, ensure_ascii=False)}')
    ctx.close(); b.close()


def main():
    from playwright.sync_api import sync_playwright
    os.environ.setdefault('DISPLAY', ':55')
    with sync_playwright() as p:
        for label, base, prefix, user, pwd, mx in SITES:
            try:
                run_site(p, label, base, prefix, user, pwd, mx)
            except Exception as e:
                report['notes'].append(f'{label} 中断: {str(e)[:200]}')
                log(f'[{label}] FATAL {e}')
    json.dump(report, open(OUT + '/report.json', 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
    log('REPORT_WRITTEN ' + OUT + '/report.json')


main()
