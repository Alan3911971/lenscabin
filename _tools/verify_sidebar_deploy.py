#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""侧边栏标准化 · 部署后验证（v2，服务器本机跑，127.0.0.1 直连绕过外网）

由 _tools/gen_sidebar_deploy_verify.py 生成，勿手改。
与 v1 的差别：会话失效不再伪装成"无侧栏"；每条路由给出归因；已知死链显式跳过。
"""
import hashlib
import http.cookiejar
import json
import re
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request

M = 'http://127.0.0.1:8090'
A = 'http://127.0.0.1:8089'
SAAS_HOST = 'saas.lenscabin.com'

MERCHANT_ROUTES = [ "agent-workbench", "ai/brand/onboarding", "ai/geo", "ai/geo-diagnose", "ai/geo-inspect", "ai/geo-knowledge", "ai/geo-leads", "ai/geo-questions", "ai/geo-sources", "ai/pipeline", "board/fullscreen", "brands", "categories", "charges", "comments", "dashboard", "decorations", "devices", "dict-config", "dict-config/list", "erp/agent", "erp/agent/price-suggest", "erp/analytics", "erp/bom", "erp/customers", "erp/finance", "erp/inv-ops", "erp/kanban", "erp/materials", "erp/materials/tx", "erp/orders", "erp/outsource", "erp/qc", "erp/stagnant", "erp/stocktake", "erp/trace", "erp/wages", "erp/work-orders", "erp/work-orders/create", "face-recommends", "finance", "fission-orders", "flash-sale-orders", "frames/create", "group-buy", "group-buy-orders", "guide-orders", "guide-orders/search-frames", "guide-orders/search-lenses", "guide-orders/search-member", "guide-orders/tryon-unassigned-count", "guide-report", "guide-settlements", "inventory", "inventory/inbounds", "inventory/inbounds/create", "inventory/logs", "inventory/outbounds", "inventory/outbounds/create", "inventory/overview", "inventory/stocktakes", "inventory/stocktakes/create", "inventory/transfers", "inventory/transfers/create", "lenses/create", "marketing", "marketing/coupon-records", "marketing/coupons", "marketing/flash-sales", "marketing/group-buys", "marketing/group-instances", "media", "monitor", "multi-discounts", "optical-packages", "orders", "payments", "platform-accounts", "price-zones", "processing", "production", "products", "products/create", "products/search-json", "profit-settlements", "purchases", "purchases-old", "quota/store-pricing", "quota/store-purchases", "recharge", "reconciliation", "refunds", "roles", "settlements", "shop-templates", "staff/create", "store-config", "store-purchase-outbound-new", "store-purchase-payments-new", "store-purchases-new", "stores", "sys-logs", "tryon-media", "tryon-sessions", "tryon-stats", "warehouse/outbound", "warehouse/outbound/create", "withdrawals", "wx-binding" ]
ADMIN_ROUTES = [ "billing/invoices", "dashboard", "dashboard/today", "products/add", "publish/content", "purchase-records", "quota/model", "quota/purchases", "quota/recharge", "quota/report", "quota/tryon", "saas/config", "saas/factories", "saas/logs", "sites", "store/content/create", "store/customer/shop", "store/finance/dividend", "store/finance/guide-commission", "store/finance/overview", "store/finance/statement", "store/finance/withdraw", "store/fission/create", "store/flash-sale/add", "store/frames", "store/frames/create", "store/group-buy/add", "store/guide-order/ai-chat", "store/guide-order/create", "store/guide-report/tryon-stats", "store/guide/add", "store/market/face-recommend", "store/market/package", "store/market/price-zone", "store/mavis/aftersale", "store/mavis/content", "store/mavis/data", "store/mavis/frontend", "store/mavis/marketing", "store/mavis/product", "store/mavis/video", "store/members/create", "store/notify/templates", "store/pickup/overdue", "store/pos/create", "store/prescription/create", "store/promotion/coupons/create", "store/promotion/create", "store/purchase/create", "store/quota/purchase", "store/refunds/reviewers", "store/report/dashboard", "store/service/followup", "store/service/notify", "store/service/refund", "store/service/repair", "store/service/shift", "store/shipping/add", "store/shop-design/brand", "store/shop-design/images", "store/shop-design/templates", "store/staff/create", "store/staff/password", "store/tryon/dashboard", "store/tryon/records", "users", "volc-accounts", "volc-accounts/create", "volc-accounts/providers", "wechat-pay", "wechat-pay/create" ]

# 已知死链：不算回归，但每次跑都要让人看见跳过了什么
DEAD = { "merchant": {}, "admin": { "store/stores": "2026-10-23 从侧栏移除：无 Controller 映射、无模板，2026-09-08 进仓起必 404", "store/production": "2026-10-23 从侧栏移除：无 Controller 映射、无模板" } }

EMOJI_RE = re.compile('[\U0001F000-\U0001FAFF\u2600-\u27BF\u2B00-\u2BFF]')


class NoRedirect(urllib.request.HTTPRedirectHandler):
    """不要让 urllib 自动跟随 302 —— 登录成没成功，判据就是那个 302。"""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def make_opener(follow=True, cj=None):
    cj = cj if cj is not None else http.cookiejar.CookieJar()
    handlers = [urllib.request.HTTPCookieProcessor(cj)]
    if not follow:
        handlers.append(NoRedirect())
    return urllib.request.build_opener(*handlers), cj


def get(op, url, host=None, timeout=25):
    """返回 (code, final_url, text, content_type)。HTTP 错误码不抛异常，统一返回值。"""
    req = urllib.request.Request(url)
    if host:
        req.add_header('Host', host)
    try:
        r = op.open(req, timeout=timeout)
        raw = r.read()
        return r.getcode(), r.geturl(), raw.decode('utf-8', 'replace'), r.headers.get('Content-Type', '')
    except urllib.error.HTTPError as e:
        raw = e.read() if hasattr(e, 'read') else b''
        return e.code, url, raw.decode('utf-8', 'replace'), e.headers.get('Content-Type', '')
    except Exception as e:  # 连接被拒、超时
        return 0, url, 'ERR:%s' % e, ''


def post_login(url, body, host=None):
    """登录：不跟随重定向，只看状态码。成功 = 302。

    返回 (code, location, 带登录态的跟随式 opener)。
    注意 v1 的错就错在这：只看 code 甚至不看 code，后面所有请求被弹回登录页，
    而登录页是 200 且没有 admin-sidebar，于是乖乖被记成「无侧栏」。
    """
    op, cj = make_opener(follow=False)
    data = urllib.parse.urlencode(body).encode()
    req = urllib.request.Request(url, data=data)
    if host:
        req.add_header('Host', host)
    code, loc = 0, ''
    try:
        r = op.open(req, timeout=25)
        code, loc = r.getcode(), r.headers.get('Location', '')
    except urllib.error.HTTPError as e:
        code, loc = e.code, e.headers.get('Location', '')
    except Exception:
        return 0, '', None
    follow_op, _ = make_opener(follow=True, cj=cj)
    return code, loc, follow_op


def session_alive(op, probe, host, login_hint):
    """会话健康检查：探测页若落到登录页，说明前面那个 302 是"退回登录"，不是"进后台"。"""
    code, final, text, _ = get(op, probe, host)
    if code != 200:
        return False, 'probe HTTP %s' % code
    if '/login' in final.lower():
        return False, '被重定向到登录页: %s' % final
    if login_hint in text and 'name="password"' in text:
        return False, '返回内容仍是登录表单'
    return True, final


def scan(op, base, routes, host, label):
    """逐条扫路由并归因。

    v1 只有 ok/无侧栏/非200 三桶，结果"91 有侧栏 / 18 无侧栏"既不像失败也说不清，
    因为那 18 条里混着 AJAX 端点（body 只有几十字节的 JSON）和全屏工作台。
    现在分开记：接口/片段（本来就不是页面，不算异常）、无侧栏页面（要人判是否合理）。
    """
    ok, api, nosb, non200, sess, redir = 0, [], [], [], 0, []
    for p in routes:
        url = '%s/%s' % (base, p)
        code, final, text, ctype = get(op, url, host)
        if code != 200:
            non200.append((p, code))
            continue
        if '/login' in final.lower():
            sess += 1
            continue
        body_len = len(text)
        if 'admin-sidebar' not in text:
            low = text[:2000].lower()
            is_api = ('json' in ctype) or (body_len < 400 and '<html' not in low and '<body' not in low)
            if is_api:
                api.append((p, body_len, ctype.split(';')[0] or '-'))
            else:
                t = re.search(r'<title>(.*?)</title>', text, re.S)
                nosb.append((p, body_len, (t.group(1).strip()[:40] if t else '-')))
            continue
        ok += 1
        rel = final[len(base) + 1:] if final.startswith(base + '/') else final
        if rel != p:
            redir.append((p, rel))
    print('  [%s] ok=%d  接口/片段=%d  无侧栏页面=%d  非200=%d  落登录页=%d  重定向=%d'
          % (label, ok, len(api), len(nosb), len(non200), sess, len(redir)))
    for p, blen, ctype in api:
        print('     接口   %-42s body=%-6d %s' % (p, blen, ctype))
    for p, blen, title in nosb:
        print('     无侧栏 %-42s body=%-6d title=%s' % (p, blen, title))
    for p, code in non200:
        print('     非200  %-42s code=%s' % (p, code))
    for p, rel in redir:
        print('     重定向 %-42s -> %s' % (p, rel))
    return dict(ok=ok, api=len(api), nosb=len(nosb), non200=len(non200), sess=sess,
                redir=len(redir), routes=len(routes),
                api_list=[x[0] for x in api],
                nosb_list=[x[0] for x in nosb], non200_list=non200,
                redir_list=redir)


def sidebar_segment(page):
    """截出侧栏 DOM，避免把正文里的 emoji 算成侧栏问题。"""
    i = page.find('admin-sidebar')
    if i < 0:
        return ''
    seg = page[i:i + 60000]
    for end in ('</aside>', '</nav>'):
        j = seg.find(end)
        if j > 0:
            seg = seg[:j]
    return seg


def sha(text):
    return hashlib.sha256(text.encode('utf-8', 'replace')).hexdigest()


def main():
    summary = {}

    print('===== 1. CSS 是否为本次发布版本（sha256） =====')
    _, _, a_css, _ = get(urllib.request.build_opener(), A + '/static/admin/admin.css', SAAS_HOST)
    _, _, m_css, _ = get(urllib.request.build_opener(), M + '/static/merchant/merchant.css')
    _, _, a_theme, _ = get(urllib.request.build_opener(), A + '/static/admin/theme.css', SAAS_HOST)
    _, _, m_theme, _ = get(urllib.request.build_opener(), M + '/static/merchant/theme.css')
    print('  admin.css    %s (%d bytes)' % (sha(a_css), len(a_css)))
    print('  merchant.css %s (%d bytes)' % (sha(m_css), len(m_css)))
    print('  admin theme  %s' % sha(a_theme))
    print('  merch theme  %s' % sha(m_theme))
    summary['css'] = {'admin': sha(a_css), 'merchant': sha(m_css)}

    print('')
    print('===== 2. 侧栏关键规则是否落到线上 CSS =====')
    rules = [
        ('admin 滚动条槽恒占位', a_css, 'scrollbar-gutter:stable'),
        ('admin 徽章锁高 17px', a_css, 'height:17px'),
        ('admin 行内不换行 group', a_css, 'row-gap:0'),
        ('admin Firefox 兜底', a_css, 'supports not selector(::-webkit-scrollbar)'),
        ('merchant 收起藏子菜单', m_css, '.admin-sidebar.collapsed .menu-group.open > .menu-sub'),
        ('merchant 收起只留图标', m_css, 'font-size:0'),
        ('merchant 收起折叠按钮', m_css, '.admin-sidebar.collapsed .brand .btn-icon'),
        ('merchant 收起 hide span', m_css, '.admin-sidebar.collapsed nav a.nav-link > span'),
    ]
    miss = []
    for name, css, probe in rules:
        if probe in css:
            print('  OK   %s' % name)
        else:
            print('  MISS %s  (%s)' % (name, probe))
            miss.append(name)
    summary['css_rules_miss'] = miss

    print('')
    print('===== 3. 登录（判据 = 302） =====')
    c1, l1, mop = post_login(M + '/merchant/login', {'username': 'admin', 'password': 'admin123'})
    print('  merchant login -> %s  Location=%s' % (c1, l1 or '-'))
    alive_m, info_m = session_alive(mop, M + '/merchant/board/fullscreen', None, 'merchant')
    print('  merchant 会话: %s (%s)' % ('OK' if alive_m else 'FAIL', info_m))

    c2, l2, aop = post_login(A + '/admin/login', {'username': 'saas_admin', 'password': 'admin123'}, SAAS_HOST)
    print('  saas login     -> %s  Location=%s' % (c2, l2 or '-'))
    alive_a, info_a = session_alive(aop, A + '/admin/dashboard', SAAS_HOST, 'admin')
    print('  saas 会话: %s (%s)' % ('OK' if alive_a else 'FAIL', info_a))

    if not alive_m or not alive_a:
        print('')
        print('!! 会话没进后台，后面的路由统计全无意义，直接停。')
        print('   merchant=%s  saas=%s' % (alive_m, alive_a))
        print('SUMMARY_JSON ' + json.dumps({'abort': 'session_fail',
                                           'merchant_alive': alive_m,
                                           'saas_alive': alive_a}, ensure_ascii=False))
        return 2
    summary['login'] = {'merchant': c1, 'saas': c2}

    print('')
    print('===== 4. 商家后台页面（%d 条，含 %d 条已知死链已跳过） ====='
          % (len(MERCHANT_ROUTES), len(DEAD.get('merchant', {}))))
    for p, why in DEAD.get('merchant', {}).items():
        print('     跳过 %-40s %s' % (p, why))
    summary['merchant'] = scan(mop, M + '/merchant', MERCHANT_ROUTES, None, 'merchant')

    print('')
    print('===== 5. SaaS 后台页面（%d 条，含 %d 条已知死链已跳过） ====='
          % (len(ADMIN_ROUTES), len(DEAD.get('admin', {}))))
    for p, why in DEAD.get('admin', {}).items():
        print('     跳过 %-40s %s' % (p, why))
    summary['admin'] = scan(aop, A + '/admin', ADMIN_ROUTES, SAAS_HOST, 'saas')

    print('')
    print('===== 6. Bootstrap 空类名残留 =====')
    _, _, dash, _ = get(aop, A + '/admin/dashboard', SAAS_HOST)
    print('  badge bg-success 残留: %d' % dash.count('badge bg-success'))
    print('  badge badge-success  : %d' % dash.count('badge badge-success'))
    summary['bg_success_left'] = dash.count('badge bg-success')

    print('')
    print('===== 7. 侧栏 emoji 残留（应为 0） =====')
    # 只统计侧栏 DOM 段内的 emoji，正文里的 emoji 不算侧栏问题
    for label, op, url, host in (('merchant', mop, M + '/merchant/brands', None),
                                 ('saas', aop, A + '/admin/store/orders', SAAS_HOST)):
        _, _, page, _ = get(op, url, host)
        seg = sidebar_segment(page)
        hits = EMOJI_RE.findall(seg)
        sect = seg.count('sidebar-section-title')
        note = ''
        if sect == 0:
            # 假绿的元凶：saas_admin 角色看到的是平铺菜单，没有分组标题，
            # 而 emoji 全挂在分组标题上 —— 这一页无论模板改没改都查不出 emoji。
            note = '（该角色侧栏无分组标题，页面层验不出，须比对 jar 内 layout.html）'
        print('  %-9s emoji=%d  分组标题=%d  %s%s'
              % (label, len(hits), sect, ''.join(sorted(set(hits))), note))
        summary['emoji_' + label] = len(hits) if sect or label == 'merchant' else 'N/A'
        summary['sect_' + label] = sect

    print('')
    print('===== 8. 服务状态 =====')
    for u in ('lenscabin-admin', 'lenscabin-merchant'):
        out = subprocess.run(['systemctl', 'is-active', u], capture_output=True, text=True)
        print('  %-20s %s' % (u, out.stdout.strip()))

    print('')
    print('SUMMARY_JSON ' + json.dumps(summary, ensure_ascii=False))
    return 0


if __name__ == '__main__':
    sys.exit(main())
