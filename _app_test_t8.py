#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""T8：售后结算闭环（2026-10-22 新增）

被测对象：POST /merchant/api/app/refund/audit

守的是三件事：
  1. 退货退款必须等「确认收货」才结算，审核通过那一刻不能动钱；
  2. 结算时余额按「该单已扣 − 该单已退」封顶退回，券只在整单退货时恢复；
  3. 同一个售后单反复点审核/确认收货，一分钱都不能多退（幂等）。

为什么必须测：本能力上线前，App 售后审核只改状态，券和余额停在店里不退；
前端还写着「原路退回」。现在真退钱了，退错就是真金白银。

用法：python3 /root/_app_test_t8.py
"""
import json
import os
import subprocess

import requests

BASE = 'https://lenscabin.com'
API = BASE + '/merchant/api/app'
PW_FILE = '/root/mysql_pw_20261022.txt'
DB = 'lenscabin_com'
DBUSER = 'lenscabin_com'

MEMBER_ID = 17
MEMBER_PHONE = '19587200443'

RESULT = []


def mysql_pw():
    with open(PW_FILE, 'r', encoding='utf-8') as f:
        return f.read().splitlines()[0].split(': ')[-1].strip()


def sql(q, db=DB):
    env = dict(os.environ, MYSQL_PWD=mysql_pw())
    p = subprocess.run(['mysql', '-u' + DBUSER, db, '-N', '-B', '-e', q],
                       env=env, capture_output=True, text=True, timeout=60)
    if p.returncode != 0:
        raise RuntimeError('SQL 失败: %s\n%s' % (q[:200], p.stderr[:500]))
    return p.stdout.strip()


def one(q, db=DB):
    out = sql(q, db)
    return out.splitlines()[0].strip() if out else ''


def ins(q, db=DB):
    env = dict(os.environ, MYSQL_PWD=mysql_pw())
    p = subprocess.run(['mysql', '-u' + DBUSER, db, '-N', '-B', '-e', q + '; SELECT LAST_INSERT_ID();'],
                       env=env, capture_output=True, text=True, timeout=60)
    if p.returncode != 0:
        raise RuntimeError('INSERT 失败: %s\n%s' % (q[:200], p.stderr[:500]))
    return int(p.stdout.strip().splitlines()[-1])


def api(path, body=None, token=None, method='POST', timeout=60):
    headers = {'Accept': 'application/json'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    r = requests.request(method, API + path, json=body, headers=headers,
                         timeout=timeout, verify=False)
    try:
        data = r.json() if r.text else {}
    except Exception:
        data = {'_raw': r.text[:300]}
    return r.status_code, data


def check(tc, name, cond, detail=''):
    ok = bool(cond)
    RESULT.append({'tc': tc, 'name': name, 'ok': ok, 'detail': str(detail)[:400]})
    print('  %s %-58s %s' % ('PASS' if ok else 'FAIL', name, '' if ok else detail))
    return ok


def num(v):
    try:
        return float(v)
    except Exception:
        return None


RX = ('{"rightSph":"-2.00","rightCyl":"-0.50","rightAxis":"175","leftSph":"-1.75",'
      '"leftCyl":"-0.25","leftAxis":"5","pd":"62"}')


def make_draft(total, phone=MEMBER_PHONE, items='[{"code":"LC-001","qty":1}]', name='T8售后测试'):
    q = ("INSERT INTO ai_sales_agent_order_draft "
         "(store_id,factory_id,agent_type,draft_status,customer_name,customer_phone,prescription,"
         "frame_name,lens_name,frame_price,lens_price,total_amount,guide_id,guide_name,"
         "items_json,pickup_method,shipping_address,payment_method) VALUES "
         "(1,1,'ORDER_ASSIST','PENDING','%s','%s','%s','','',0,0,%s,4,'李导购',"
         "'%s','STORE_PICKUP','','WECHAT')") % (name, phone, RX, total, items.replace("'", "''"))
    return ins(q)


def mk_coupon(amount, title):
    cid = ins("INSERT INTO lc_coupon (store_id,title,coupon_type,discount_amount,threshold_amount,"
              "total_quantity,issued_quantity,used_quantity,limit_per_person,status,channel,"
              "applicable_scope,stack_rule,refund_rule,start_time,end_time,created_at,updated_at) "
              "VALUES (1,'%s','FULL_REDUCTION',%s,0,100,1,0,1,'ACTIVE','ALL',"
              "'ALL','EXCLUSIVE','NO_RETURN',NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 1 DAY,NOW(),NOW())"
              % (title, amount))
    rid = ins("INSERT INTO lc_coupon_record (coupon_id,member_id,store_id,status,claimed_at) "
              "VALUES (%d,%d,1,'AVAILABLE',NOW())" % (cid, MEMBER_ID))
    return cid, rid


def mk_refund(order_id, amount, status='SUBMITTED', after=None, rtype='REFUND'):
    cols = 'store_id,order_id,customer_name,customer_phone,refund_amount,refund_type,status,created_at,updated_at'
    vals = ("1,%d,'T8售后测试','%s',%s,%s,'%s',NOW(),NOW()"
            % (order_id, MEMBER_PHONE, amount, "'%s'" % rtype if rtype else 'NULL', status))
    if after:
        cols += ',after_sale_type'
        vals += ",'%s'" % after
    return ins('INSERT INTO lc_store_refund (%s) VALUES (%s)' % (cols, vals))


def wallet_bal():
    v = one("SELECT CONCAT(IFNULL(cash_balance,0),'|',IFNULL(bonus_balance,0)) "
            "FROM lc_member_wallet WHERE member_id=%d AND store_id=1" % MEMBER_ID)
    return v


def main():
    try:
        import urllib3
        urllib3.disable_warnings()
    except Exception:
        pass

    print('===== 基线快照 =====')
    base = {
        'wallet_max': int(one('SELECT IFNULL(MAX(id),0) FROM lc_member_wallet')),
        'refund_max': int(one('SELECT IFNULL(MAX(id),0) FROM lc_store_refund')),
        'refund_cnt': int(one('SELECT COUNT(*) FROM lc_store_refund')),
        'wallet_cnt': int(one('SELECT COUNT(*) FROM lc_member_wallet')),
        'cprec_cnt': int(one('SELECT COUNT(*) FROM lc_coupon_record')),
    }
    print(' ', base)
    print('  生产基线 wallet 行数=%s, coupon_record 行数=%s' % (
        one('SELECT COUNT(*) FROM lc_member_wallet'), one('SELECT COUNT(*) FROM lc_coupon_record')))
    if one('SELECT COUNT(*) FROM lc_member_wallet WHERE member_id=%d' % MEMBER_ID) != '0':
        print('!! 会员 %d 已有钱包，脚本不覆盖，退出' % MEMBER_ID)
        return

    st, login = api('/login', {'username': 'li', 'password': '123123'})
    token = login.get('token')
    check('T0', '登录 li 返回 token', st == 200 and bool(token), 'status=%s %s' % (st, str(login)[:200]))
    if not token:
        return

    created = {'draft': [], 'coupon': [], 'cprec': [], 'order': [], 'refund': [], 'wallet': []}

    print('\n===== 造第一单：券 50 + 余额 100，实收 500（出码 350） =====')
    cid1, rid1 = mk_coupon(50, 'T8券A-满减50')
    wid = ins("INSERT INTO lc_member_wallet (member_id,store_id,cash_balance,bonus_balance,"
              "frozen_balance,created_at,updated_at) VALUES (%d,1,0,170.50,0,NOW(),NOW())" % MEMBER_ID)
    created['coupon'].append(cid1)
    created['cprec'].append(rid1)
    created['wallet'].append(wid)

    d1 = make_draft(500)
    created['draft'].append(d1)
    st, r1 = api('/ai/confirm', {'draftId': d1, 'finalConfirm': True, 'pickupMethod': 'STORE_PICKUP',
                                'paymentMethod': 'BALANCE', 'couponRecordId': rid1,
                                'balanceAmount': 100}, token)
    oid1 = int(r1.get('orderId') or 0)
    created['order'].append(oid1)
    check('T8.0', '开单成功（券 50 + 余额 100，出码 350）',
          r1.get('success') is True and num(r1.get('payableAmount')) == 350.0, str(r1)[:300])
    if not oid1:
        return

    # ============ 场景 1：退货退款 ============
    print('\n===== 场景 1：退货退款（审核通过不动钱，确认收货才结算） =====')
    rf1 = mk_refund(oid1, 500, after='RETURN_REFUND')
    created['refund'].append(rf1)

    st, a1 = api('/refund/audit', {'refundId': rf1, 'action': 'APPROVE',
                                   'afterSaleType': 'RETURN_REFUND', 'refundType': 'REFUND',
                                   'refundAmount': 500, 'reason': 'T8 退货退款'}, token)
    check('T8.1', 'APPROVE 成功且状态 APPROVED',
          a1.get('success') is True and a1.get('status') == 'APPROVED', str(a1)[:300])
    check('T8.2', '退货类审核通过【不】结算（无 settle）', not a1.get('settle'), str(a1.get('settle')))
    check('T8.3', '此时余额未变（仍 70.50）', wallet_bal() == '0.00|70.50', wallet_bal())
    check('T8.4', '此时券仍是 USED（不能提前退券）',
          one('SELECT status FROM lc_coupon_record WHERE id=%d' % rid1) == 'USED',
          one('SELECT status FROM lc_coupon_record WHERE id=%d' % rid1))

    st, a2 = api('/refund/audit', {'refundId': rf1, 'action': 'APPROVE',
                                   'afterSaleType': 'RETURN_REFUND', 'refundType': 'REFUND',
                                   'refundAmount': 500, 'reason': '重复提交'}, token)
    check('T8.5', '重复 APPROVE 被状态机拒绝', a2.get('success') is False
          and 'APPROVED' in str(a2.get('message')), str(a2)[:200])

    st, a3 = api('/refund/audit', {'refundId': rf1, 'action': 'RECEIVE'}, token)
    check('T8.6', 'RECEIVE 成功且状态 COMPLETED',
          a3.get('success') is True and a3.get('status') == 'COMPLETED', str(a3)[:300])
    settle = a3.get('settle') or {}
    check('T8.7', '余额退回 100（170.50 复原）', wallet_bal() == '0.00|170.50', wallet_bal())
    check('T8.8', 'settle.balanceRefund=100', num(settle.get('balanceRefund')) == 100.0, settle)
    check('T8.9', 'settle.couponRestored=50', num(settle.get('couponRestored')) == 50.0, settle)
    check('T8.10', 'settle.cashPending=350（500-100-50，微信该退的部分）',
          num(settle.get('cashPending')) == 350.0, settle)
    rec = one('SELECT CONCAT(status,"|",IFNULL(order_id,0),"|",IFNULL(used_amount,0)) '
              'FROM lc_coupon_record WHERE id=%d' % rid1)
    check('T8.11', '券恢复 AVAILABLE 且清空 order_id / used_amount', rec == 'AVAILABLE|0|0.00', rec)
    check('T8.12', '券模板 used_quantity 回退到 0',
          one('SELECT used_quantity FROM lc_coupon WHERE id=%d' % cid1) == '0',
          one('SELECT used_quantity FROM lc_coupon WHERE id=%d' % cid1))

    st, a4 = api('/refund/audit', {'refundId': rf1, 'action': 'RECEIVE'}, token)
    check('T8.13', '重复 RECEIVE 被拒绝（防重复退钱）', a4.get('success') is False, str(a4)[:200])
    check('T8.14', '重复 RECEIVE 后余额没再涨（仍 170.50）', wallet_bal() == '0.00|170.50', wallet_bal())
    refund_tx = one("SELECT CONCAT(COUNT(*),'|',IFNULL(SUM(amount),0)) FROM lc_wallet_transaction "
                    "WHERE source_order_id=%d AND tx_type='REFUND'" % oid1)
    check('T8.15', '本单只有 1 条 REFUND 流水，合计 100', refund_tx == '1|100.00', refund_tx)

    # ============ 场景 2：仅退款 + 部分退款 ============
    print('\n===== 场景 2：仅退款 100（部分），余额封顶、券不退 =====')
    cid2, rid2 = mk_coupon(30, 'T8券B-满减30')
    created['coupon'].append(cid2)
    created['cprec'].append(rid2)
    d2 = make_draft(300)
    created['draft'].append(d2)
    st, r2 = api('/ai/confirm', {'draftId': d2, 'finalConfirm': True, 'pickupMethod': 'STORE_PICKUP',
                                'paymentMethod': 'BALANCE', 'couponRecordId': rid2,
                                'balanceAmount': 50}, token)
    oid2 = int(r2.get('orderId') or 0)
    created['order'].append(oid2)
    check('T8.16', '第二单开单成功（券30+余额50，出码220）',
          r2.get('success') is True and num(r2.get('payableAmount')) == 220.0, str(r2)[:300])

    bal_before = wallet_bal()   # 0.00|120.50
    rf2 = mk_refund(oid2, 100, after='ONLY_REFUND')
    created['refund'].append(rf2)
    st, b1 = api('/refund/audit', {'refundId': rf2, 'action': 'APPROVE',
                                   'afterSaleType': 'ONLY_REFUND', 'refundType': 'REFUND',
                                   'refundAmount': 100, 'reason': 'T8 部分仅退款'}, token)
    s2 = b1.get('settle') or {}
    check('T8.17', '仅退款审核通过即结算', b1.get('success') is True and bool(s2), str(b1)[:300])
    check('T8.18', '余额只退 50（本单实扣 50，不能按退款额 100 退）',
          num(s2.get('balanceRefund')) == 50.0, s2)
    check('T8.19', '余额变化 = +50', wallet_bal() == '0.00|170.50',
          'before=%s after=%s' % (bal_before, wallet_bal()))
    check('T8.20', '部分退款【不】退券（券仍 USED）',
          one('SELECT status FROM lc_coupon_record WHERE id=%d' % rid2) == 'USED',
          one('SELECT status FROM lc_coupon_record WHERE id=%d' % rid2))
    check('T8.21', 'settle.cashPending=50（100-50）', num(s2.get('cashPending')) == 50.0, s2)
    check('T8.22', '返回提示说明券未退（couponWholeOrderOnly=true）',
          s2.get('couponWholeOrderOnly') is True, s2)

    # ============ 场景 3：纯微信单，不得凭空造余额 ============
    print('\n===== 场景 3：纯微信单退款，不得凭空产生余额 =====')
    d3 = make_draft(200)
    created['draft'].append(d3)
    st, r3 = api('/ai/confirm', {'draftId': d3, 'finalConfirm': True, 'pickupMethod': 'STORE_PICKUP',
                                'paymentMethod': 'WECHAT'}, token)
    oid3 = int(r3.get('orderId') or 0)
    created['order'].append(oid3)
    check('T8.23', '第三单开单成功（无券无余额，实收 200）',
          r3.get('success') is True and num(r3.get('payableAmount')) == 200.0, str(r3)[:300])

    wallets_before = one('SELECT COUNT(*) FROM lc_member_wallet')
    rf3 = mk_refund(oid3, 200, after='ONLY_REFUND')
    created['refund'].append(rf3)
    st, c1 = api('/refund/audit', {'refundId': rf3, 'action': 'APPROVE',
                                   'afterSaleType': 'ONLY_REFUND', 'refundType': 'REFUND',
                                   'refundAmount': 200, 'reason': 'T8 纯微信退款'}, token)
    s3 = c1.get('settle') or {}
    check('T8.24', '审核成功', c1.get('success') is True, str(c1)[:200])
    check('T8.25', '余额退回 0（本单没扣过余额）', num(s3.get('balanceRefund')) == 0.0, s3)
    check('T8.26', '没有新建钱包（行数不变）',
          one('SELECT COUNT(*) FROM lc_member_wallet') == wallets_before,
          '%s -> %s' % (wallets_before, one('SELECT COUNT(*) FROM lc_member_wallet')))
    check('T8.27', 'cashPending=200（全额走微信/线下）', num(s3.get('cashPending')) == 200.0, s3)
    check('T8.28', '没有凭空写出 REFUND 流水',
          one("SELECT COUNT(*) FROM lc_wallet_transaction WHERE source_order_id=%d" % oid3) == '0',
          one("SELECT COUNT(*) FROM lc_wallet_transaction WHERE source_order_id=%d" % oid3))

    # ============ 清理 ============
    print('\n===== 清理（按显式 id） =====')

    def inlist(ids):
        vals = [str(int(i)) for i in ids if i]
        return ','.join(vals) if vals else '0'

    draft_ids = [x for x in created['draft'] if x]
    coupon_ids = [x for x in created['coupon'] if x]
    cprec_ids = [x for x in created['cprec'] if x]
    order_ids = [x for x in created['order'] if x]
    refund_ids = [x for x in created['refund'] if x]
    wallet_ids = [x for x in created['wallet'] if x]

    order_nos = []
    if order_ids:
        order_nos = [x for x in sql('SELECT DISTINCT order_no FROM lc_spectacle_order '
                                    'WHERE id IN (%s)' % inlist(order_ids)).splitlines() if x.strip()]
    site_ids = []
    if order_nos:
        nos = ','.join("'%s'" % n for n in order_nos)
        site_ids = [int(x) for x in sql('SELECT id FROM lc_order WHERE order_no IN (%s)' % nos).splitlines() if x.strip()]

    if site_ids:
        sql('DELETE FROM lc_order_item WHERE order_id IN (%s)' % inlist(site_ids))
        sql('DELETE FROM lc_order WHERE id IN (%s)' % inlist(site_ids))
    sql('DELETE FROM lc_payment_record WHERE order_id IN (%s)' % inlist(order_ids))
    sql('DELETE FROM lc_wallet_transaction WHERE source_order_id IN (%s)' % inlist(order_ids))
    if refund_ids:
        sql('DELETE FROM lc_store_refund WHERE id IN (%s)' % inlist(refund_ids))
    if order_ids:
        sql('DELETE FROM lc_spectacle_order WHERE id IN (%s)' % inlist(order_ids))
    if cprec_ids:
        sql('DELETE FROM lc_coupon_record WHERE id IN (%s)' % inlist(cprec_ids))
    if coupon_ids:
        sql('DELETE FROM lc_coupon WHERE id IN (%s)' % inlist(coupon_ids))
    if wallet_ids:
        sql('DELETE FROM lc_member_wallet WHERE id IN (%s)' % inlist(wallet_ids))
    if draft_ids:
        sql('DELETE FROM ai_sales_agent_order_draft WHERE id IN (%s)' % inlist(draft_ids))

    left = 0
    for tbl, ids in [('lc_store_refund', refund_ids), ('lc_coupon', coupon_ids),
                     ('lc_coupon_record', cprec_ids), ('lc_member_wallet', wallet_ids),
                     ('lc_spectacle_order', order_ids), ('ai_sales_agent_order_draft', draft_ids)]:
        if ids:
            left += int(one('SELECT COUNT(*) FROM %s WHERE id IN (%s)' % (tbl, inlist(ids))))
    check('CL0', '本次造的数据全部删除（残留 0 行）', left == 0, 'left=%s' % left)
    check('CL1', '钱包回到基线行数',
          one('SELECT COUNT(*) FROM lc_member_wallet') == str(base['wallet_cnt']),
          '%s vs %s' % (one('SELECT COUNT(*) FROM lc_member_wallet'), base['wallet_cnt']))
    check('CL2', '领券记录回到基线行数',
          one('SELECT COUNT(*) FROM lc_coupon_record') == str(base['cprec_cnt']),
          '%s vs %s' % (one('SELECT COUNT(*) FROM lc_coupon_record'), base['cprec_cnt']))
    check('CL3', '售后单回到基线行数',
          one('SELECT COUNT(*) FROM lc_store_refund') == str(base['refund_cnt']),
          '%s vs %s' % (one('SELECT COUNT(*) FROM lc_store_refund'), base['refund_cnt']))

    total = len(RESULT)
    bad = [r for r in RESULT if not r['ok']]
    print('\n===== 汇总：%d/%d 通过 =====' % (total - len(bad), total))
    for r in bad:
        print('  FAIL %s %s | %s' % (r['tc'], r['name'], r['detail']))
    with open('/root/_app_test_t8_result.json', 'w', encoding='utf-8') as f:
        json.dump(RESULT, f, ensure_ascii=False, indent=1)
    print('  结果已写 /root/_app_test_t8_result.json')


if __name__ == '__main__':
    main()
