#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""T8-UI：售后审核页的结算提示是否与实际退钱一致（2026-10-22）

为什么单独测前端：这轮把「原路退回」这句改成了按后端结算构成显示。
改坏的表现是静默的 —— toast 永远不出现、或还是旧文案，店员就会以为钱退了。
（2026-10-22 上一轮踩过：104 条接口断言全绿，但提交按钮从上线起就是禁用的。）

用法：DISPLAY=:55 python3 /root/_app_test_t8ui.py
"""
import json

import _app_test_t8 as t8
from playwright.sync_api import sync_playwright

BASE = 'https://lenscabin.com/storeapp/'
API = 'https://lenscabin.com'
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'

R = []


def check(tc, name, cond, detail=''):
    ok = bool(cond)
    R.append({'tc': tc, 'name': name, 'ok': ok, 'detail': str(detail)[:300]})
    print('  %s %-56s %s' % ('PASS' if ok else 'FAIL', name, '' if ok else detail))
    return ok


def login():
    import ssl
    import urllib.request
    ctx = ssl.create_default_context()
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE
    data = json.dumps({'username': 'li', 'password': '123123'}).encode()
    req = urllib.request.Request(API + '/merchant/api/app/login', data=data,
                                 headers={'Content-Type': 'application/json'})
    with urllib.request.urlopen(req, context=ctx, timeout=30) as f:
        return json.loads(f.read().decode()).get('token')


def main():
    try:
        import urllib3
        urllib3.disable_warnings()
    except Exception:
        pass

    base_wallet = int(t8.one('SELECT COUNT(*) FROM lc_member_wallet'))
    base_cprec = int(t8.one('SELECT COUNT(*) FROM lc_coupon_record'))

    token = login()
    check('U0', '登录拿到 token', bool(token), 'len=%d' % len(token or ''))
    if not token:
        return

    # 造一单：券 30 + 余额 50，实收 300（出码 220）
    cid, rid = t8.mk_coupon(30, 'T8UI券-满减30')
    wid = t8.ins("INSERT INTO lc_member_wallet (member_id,store_id,cash_balance,bonus_balance,"
                 "frozen_balance,created_at,updated_at) VALUES (%d,1,0,170.50,0,NOW(),NOW())"
                 % t8.MEMBER_ID)
    draft = t8.make_draft(300, name='T8UI售后测试')
    st, r = t8.api('/ai/confirm', {'draftId': draft, 'finalConfirm': True,
                                  'pickupMethod': 'STORE_PICKUP', 'paymentMethod': 'BALANCE',
                                  'couponRecordId': rid, 'balanceAmount': 50}, token)
    oid = int(r.get('orderId') or 0)
    check('U1', '前置开单成功（券30+余额50）', r.get('success') is True and oid > 0, str(r)[:250])
    if not oid:
        return

    rf = t8.mk_refund(oid, 100, after='ONLY_REFUND')
    extra_refunds = []

    try:
        with sync_playwright() as p:
            br = p.chromium.launch(executable_path=CHROME, headless=True,
                                   args=['--no-sandbox', '--no-zygote', '--disable-dev-shm-usage'])
            pg = br.new_page(viewport={'width': 390, 'height': 844})
            errs = []
            pg.on('console', lambda m: errs.append(m.text) if m.type == 'error' else None)
            pg.on('pageerror', lambda e: errs.append('pageerror: ' + str(e)))

            pg.goto(BASE + 'login.html', wait_until='domcontentloaded', timeout=60000)
            pg.evaluate("tk => localStorage.setItem('lc_app_token', tk)", token)
            pg.goto(BASE + 'refunds.html?id=%d&v=t8ui' % rf, wait_until='domcontentloaded', timeout=60000)
            pg.wait_for_timeout(2500)

            check('U2', '售后详情页加载完成（__READY）',
                  pg.evaluate("window.__READY === true"), pg.evaluate("document.title"))
            check('U3', 'doRefund 已挂上（改坏=死按钮）',
                  pg.evaluate("typeof doRefund === 'function'"))

            # 选「仅退款」（第 1 个）：审核通过即结算，走新逻辑
            pg.click('#vdType .v:nth-child(1)')
            pg.wait_for_timeout(300)
            # 方向选「仅退款」（第 3 个）
            pg.click('#vd .v:nth-child(3)')
            pg.wait_for_timeout(300)

            pg.fill('#rfamt3', '100')
            pg.fill('#rfrm3', 'T8UI 验证结算提示')
            pg.wait_for_timeout(200)

            pg.click('#rfGo')
            pg.wait_for_timeout(700)
            msg = pg.evaluate("(document.querySelector('.mini-toast')||{}).textContent || ''")
            check('U4', 'toast 出现且有内容', bool(msg.strip()), repr(msg))
            check('U5', '提示写明余额已退 50', '余额已退' in msg and '50' in msg, msg)
            check('U6', '提示写明还需原路退 50（不是笼统「原路退回」）',
                  '还需原路退' in msg and '50' in msg, msg)
            check('U7', '不再出现旧文案「已提交退款，原路退回」',
                  '已提交退款' not in msg, msg)

            # 数据侧对账：提示不能与账本矛盾
            bal = t8.one("SELECT CONCAT(IFNULL(cash_balance,0),'|',IFNULL(bonus_balance,0)) "
                         "FROM lc_member_wallet WHERE member_id=%d AND store_id=1" % t8.MEMBER_ID)
            check('U8', '账本同步：余额退回 50（120.50→170.50）', bal == '0.00|170.50', bal)

            # 三个方向都要能被后端接受（归一化不能只对「仅退款」生效）
            for idx, label in [(1, '退货退款'), (2, '换货')]:
                rfx = t8.mk_refund(oid, 0, after='ONLY_REFUND')
                extra_refunds.append(rfx)
                pg.goto(BASE + 'refunds.html?id=%d&v=t8ui2' % rfx,
                        wait_until='domcontentloaded', timeout=60000)
                pg.wait_for_timeout(1800)
                pg.click('#vdType .v:nth-child(1)')
                pg.wait_for_timeout(200)
                pg.click('#vd .v:nth-child(%d)' % idx)
                pg.wait_for_timeout(200)
                pg.fill('#rfamt3', '0')
                pg.fill('#rfrm3', 'T8UI 方向归一化验证')
                pg.click('#rfGo')
                pg.wait_for_timeout(700)
                m2 = pg.evaluate("(document.querySelector('.mini-toast')||{}).textContent || ''")
                check('U10.%d' % idx, '「%s」方向被后端接受（不再报不合法）' % label,
                      '不合法' not in m2 and '失败' not in m2 and bool(m2.strip()), m2)

            br.close()

        check('U9', '无 console error / pageerror', len(errs) == 0, errs[:3])
    finally:
        # 清理（按显式 id）
        order_nos = t8.sql('SELECT order_no FROM lc_spectacle_order WHERE id=%d' % oid).strip()
        if order_nos:
            site_ids = [x for x in t8.sql("SELECT id FROM lc_order WHERE order_no='%s'"
                                          % order_nos).splitlines() if x.strip()]
            if site_ids:
                ids = ','.join(site_ids)
                t8.sql('DELETE FROM lc_order_item WHERE order_id IN (%s)' % ids)
                t8.sql('DELETE FROM lc_order WHERE id IN (%s)' % ids)
        t8.sql('DELETE FROM lc_payment_record WHERE order_id=%d' % oid)
        t8.sql('DELETE FROM lc_wallet_transaction WHERE source_order_id=%d' % oid)
        t8.sql('DELETE FROM lc_store_refund WHERE id=%d' % rf)
        for x in extra_refunds:
            t8.sql('DELETE FROM lc_store_refund WHERE id=%d' % x)
        t8.sql('DELETE FROM lc_spectacle_order WHERE id=%d' % oid)
        t8.sql('DELETE FROM lc_coupon_record WHERE id=%d' % rid)
        t8.sql('DELETE FROM lc_coupon WHERE id=%d' % cid)
        t8.sql('DELETE FROM lc_member_wallet WHERE id=%d' % wid)
        t8.sql('DELETE FROM ai_sales_agent_order_draft WHERE id=%d' % draft)
        check('CL0', '钱包回到基线行数',
              t8.one('SELECT COUNT(*) FROM lc_member_wallet') == str(base_wallet),
              '%s vs %s' % (t8.one('SELECT COUNT(*) FROM lc_member_wallet'), base_wallet))
        check('CL1', '领券记录回到基线行数',
              t8.one('SELECT COUNT(*) FROM lc_coupon_record') == str(base_cprec),
              '%s vs %s' % (t8.one('SELECT COUNT(*) FROM lc_coupon_record'), base_cprec))

    total = len(R)
    bad = [x for x in R if not x['ok']]
    print('\n===== 汇总：%d/%d 通过 =====' % (total - len(bad), total))
    for x in bad:
        print('  FAIL %s %s | %s' % (x['tc'], x['name'], x['detail']))


if __name__ == '__main__':
    main()
