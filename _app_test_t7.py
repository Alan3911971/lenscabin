#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""T7：券核销 + 余额扣款 + 支付方式组合（2026-10-22 新增能力）

被测对象：POST /merchant/api/app/ai/confirm
  · 券必须原子核销（status AVAILABLE→USED，影响 0 行即拒单）
  · 余额必须原子扣款（deductIfEnough，扣不动拒单）
  · 出付款码金额 = 实收 − 券抵扣 − 余额抵扣（不能按全额出码多收）
  · 全额抵扣 → 订单 PAID、不出码、前台单同步 PAID
  · 幂等：重复确认不重复核销、不重复扣款

数据说明：生产 lc_member_wallet 为 0 行、lc_coupon_record 为 0 行、
券模板 1 张还是 DRAFT —— 无任何真实券/余额数据，因此本脚本自造测试数据，
测试后按「自增主键 id > 基线」精确清理（绝不用 order_id 区间，见规矩 143）。

用法：python3 /root/_app_test_t7.py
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

# 生产真实会员（store 1），其钱包在生产是空的（0 行），测完删除即可复原
MEMBER_ID = 17
MEMBER_PHONE = '19587200443'
OTHER_MEMBER_ID = 15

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
    print('  %s %-56s %s' % ('PASS' if ok else 'FAIL', name, '' if ok else detail))
    return ok


RX = ('{"rightSph":"-2.00","rightCyl":"-0.50","rightAxis":"175","leftSph":"-1.75",'
      '"leftCyl":"-0.25","leftAxis":"5","pd":"62"}')


def make_draft(total, phone=MEMBER_PHONE, items='[{"code":"LC-001","qty":1}]', name='T7测试顾客'):
    q = ("INSERT INTO ai_sales_agent_order_draft "
         "(store_id,factory_id,agent_type,draft_status,customer_name,customer_phone,prescription,"
         "frame_name,lens_name,frame_price,lens_price,total_amount,guide_id,guide_name,"
         "items_json,pickup_method,shipping_address,payment_method) VALUES "
         "(1,1,'ORDER_ASSIST','PENDING','%s','%s','%s','','',0,0,%s,4,'李导购',"
         "'%s','STORE_PICKUP','','WECHAT')") % (name, phone, RX, total, items.replace("'", "''"))
    return ins(q)


def mk_coupon_record(member_id=MEMBER_ID, amount=50, title='T7测试满减券'):
    cid = ins("INSERT INTO lc_coupon (store_id,title,coupon_type,discount_amount,threshold_amount,"
              "total_quantity,issued_quantity,used_quantity,limit_per_person,status,channel,"
              "applicable_scope,stack_rule,refund_rule,start_time,end_time,created_at,updated_at) "
              "VALUES (1,'%s','FULL_REDUCTION',%s,0,100,1,0,1,'ACTIVE','ALL',"
              "'ALL','EXCLUSIVE','NO_RETURN',NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 1 DAY,NOW(),NOW())"
              % (title, amount))
    rid = ins("INSERT INTO lc_coupon_record (coupon_id,member_id,store_id,status,claimed_at) "
              "VALUES (%d,%d,1,'AVAILABLE',NOW())" % (cid, member_id))
    return cid, rid


def main():
    try:
        import urllib3
        urllib3.disable_warnings()
    except Exception:
        pass

    print('===== 基线快照 =====')
    base = {
        'draft': int(one('SELECT COUNT(*) FROM ai_sales_agent_order_draft')),
        'draft_max': int(one('SELECT IFNULL(MAX(id),0) FROM ai_sales_agent_order_draft')),
        'so_max': int(one('SELECT IFNULL(MAX(id),0) FROM lc_spectacle_order')),
        'o_max': int(one('SELECT IFNULL(MAX(id),0) FROM lc_order')),
        'items_max': int(one('SELECT IFNULL(MAX(id),0) FROM lc_order_item')),
        'pay_max': int(one('SELECT IFNULL(MAX(id),0) FROM lc_payment_record')),
        'coupon_max': int(one('SELECT IFNULL(MAX(id),0) FROM lc_coupon')),
        'cprec_max': int(one('SELECT IFNULL(MAX(id),0) FROM lc_coupon_record')),
        'wallet_max': int(one('SELECT IFNULL(MAX(id),0) FROM lc_member_wallet')),
        'wtx_max': int(one('SELECT IFNULL(MAX(id),0) FROM lc_wallet_transaction')),
    }
    print(' ', base)
    print('  生产基线：wallet=%s cprec=%s' % (
        one('SELECT COUNT(*) FROM lc_member_wallet'), one('SELECT COUNT(*) FROM lc_coupon_record')))

    wallet_row = one('SELECT IFNULL(id,0) FROM lc_member_wallet WHERE member_id=%d' % MEMBER_ID)
    if wallet_row and wallet_row != '0':
        print('!! 该会员已有钱包 id=%s，脚本不覆盖，退出' % wallet_row)
        return

    print('\n===== 造测试数据 =====')
    cid1, rid1 = mk_coupon_record(amount=50, title='T7券A-满减50')
    wid = ins("INSERT INTO lc_member_wallet (member_id,store_id,cash_balance,bonus_balance,"
              "frozen_balance,created_at,updated_at) VALUES (%d,1,0,170.50,0,NOW(),NOW())" % MEMBER_ID)
    print('  券模板=%d 券记录=%d 钱包=%d（赠送 170.50）' % (cid1, rid1, wid))

    st, login = api('/login', {'username': 'li', 'password': '123123'})
    token = login.get('token')
    check('T0', '登录 li 返回 token', st == 200 and bool(token), 'status=%s %s' % (st, str(login)[:200]))
    if not token:
        return

    # ============ TC1 预检：券带 recordId 与可抵金额 ============
    print('\n===== TC1 预检返回券明细 =====')
    d1 = make_draft(500)
    st, r1 = api('/ai/confirm', {'draftId': d1}, token)
    cps = r1.get('coupons') or []
    hit = [c for c in cps if c.get('recordId') == rid1]
    check('TC1.1', '预检 needConfirm=true', r1.get('needConfirm') is True, str(r1)[:300])
    check('TC1.2', '预检券列表含本券（按 recordId 命中）', len(hit) == 1, 'coupons=%s' % cps)
    check('TC1.3', '券可抵金额 deduct=50（不是模板 id 冒充记录 id）',
          hit and float(hit[0].get('deduct') or 0) == 50.0, str(hit))

    # ============ TC2 确认：券 50 + 余额 100，实收 500 ============
    print('\n===== TC2 券+余额部分抵扣，出码 350 =====')
    st, r2 = api('/ai/confirm', {'draftId': d1, 'finalConfirm': True, 'pickupMethod': 'STORE_PICKUP',
                                 'paymentMethod': 'BALANCE', 'couponRecordId': rid1,
                                 'balanceAmount': 100}, token)
    check('TC2.1', '确认成功', r2.get('success') is True, str(r2)[:400])
    check('TC2.2', '待扫码金额 payableAmount=350',
          float(r2.get('payableAmount') or -1) == 350.0, str(r2.get('payableAmount')))
    check('TC2.3', '返回 couponDeduct=50 / balanceDeduct=100',
          float(r2.get('couponDeduct') or 0) == 50.0 and float(r2.get('balanceDeduct') or 0) == 100.0,
          'cpn=%s bal=%s' % (r2.get('couponDeduct'), r2.get('balanceDeduct')))
    check('TC2.4', '出付款码 codeUrl 非空', bool(r2.get('codeUrl')), str(r2)[:300])
    oid = int(r2.get('orderId') or 0)

    print('\n===== TC3 券记录已核销且挂对订单 =====')
    rec = one("SELECT CONCAT(status,'|',IFNULL(order_id,0),'|',IFNULL(used_amount,0),'|',"
              "IF(used_at IS NULL,0,1)) FROM lc_coupon_record WHERE id=%d" % rid1)
    parts = rec.split('|')
    check('TC3.1', '券 status=USED', parts[0] == 'USED', rec)
    check('TC3.2', '券 order_id=本次配镜单 id（不是 lc_order.id）',
          int(parts[1]) == oid, '记录=%s 订单=%s' % (parts[1], oid))
    check('TC3.3', '券 used_amount=50 且 used_at 已写',
          float(parts[2]) == 50.0 and parts[3] == '1', rec)
    used_q = one('SELECT used_quantity FROM lc_coupon WHERE id=%d' % cid1)
    check('TC3.4', '券模板 used_quantity 递增到 1', used_q == '1', used_q)

    print('\n===== TC4 余额原子扣款与流水 =====')
    bal = one('SELECT CONCAT(IFNULL(cash_balance,0),\'|\',IFNULL(bonus_balance,0)) '
              'FROM lc_member_wallet WHERE id=%d' % wid)
    check('TC4.1', '钱包余额 170.50-100=70.50（先扣赠送）', bal == '0.00|70.50', bal)
    tx = one("SELECT CONCAT(COUNT(*),'|',IFNULL(SUM(amount),0),'|',"
             "IFNULL(GROUP_CONCAT(DISTINCT account_type),'-')) FROM lc_wallet_transaction "
             "WHERE source_order_id=%d AND tx_type='CONSUME'" % oid)
    check('TC4.2', '流水 1 条 CONSUME 100 记在本单', tx.startswith('1|100.00'), tx)

    print('\n===== TC5 出码金额=剩余应付（不多收） =====')
    pay = one("SELECT IFNULL(amount,-1) FROM lc_payment_record WHERE order_id=%d "
              "ORDER BY id DESC LIMIT 1" % oid)
    check('TC5.1', 'payment_record.amount=350 而非 500', pay.startswith('350'), pay)

    # ============ TC6 幂等 ============
    print('\n===== TC6 重复确认（幂等） =====')
    st, r6 = api('/ai/confirm', {'draftId': d1, 'finalConfirm': True, 'pickupMethod': 'STORE_PICKUP',
                                 'paymentMethod': 'BALANCE', 'couponRecordId': rid1,
                                 'balanceAmount': 100}, token)
    check('TC6.1', '重复确认走补码分支 retried=true', r6.get('retried') is True, str(r6)[:300])
    check('TC6.2', '订单号不变（没新建第二单）', r6.get('orderNo') == r2.get('orderNo'),
          '%s vs %s' % (r6.get('orderNo'), r2.get('orderNo')))
    n_used = one("SELECT COUNT(*) FROM lc_coupon_record WHERE coupon_id=%d AND status='USED'" % cid1)
    check('TC6.3', '券只核销 1 次', n_used == '1', n_used)
    bal6 = one('SELECT bonus_balance FROM lc_member_wallet WHERE id=%d' % wid)
    check('TC6.4', '余额只扣 1 次（仍 70.50）', bal6 == '70.50', bal6)

    # ============ TC7 已用券不能再用 ============
    print('\n===== TC7 已核销的券再次提交 =====')
    d7 = make_draft(500)
    st, r7 = api('/ai/confirm', {'draftId': d7, 'finalConfirm': True, 'pickupMethod': 'STORE_PICKUP',
                                 'paymentMethod': 'WECHAT', 'couponRecordId': rid1}, token)
    check('TC7.1', '拒绝并说明券已使用', r7.get('success') is False
          and ('已被使用' in str(r7.get('message')) or '已失效' in str(r7.get('message'))), str(r7)[:300])
    fo7 = one('SELECT IFNULL(formal_order_id,0) FROM ai_sales_agent_order_draft WHERE id=%d' % d7)
    check('TC7.2', '拒绝时草稿未挂订单（事务回滚，没建半截单）', fo7 == '0', fo7)

    # ============ TC8 余额不足 ============
    print('\n===== TC8 余额不足必须拒单，不能扣成负数 =====')
    cid8, rid8 = mk_coupon_record(amount=50, title='T7券B-满减50')
    d8 = make_draft(500)
    st, r8 = api('/ai/confirm', {'draftId': d8, 'finalConfirm': True, 'pickupMethod': 'STORE_PICKUP',
                                 'paymentMethod': 'BALANCE', 'balanceAmount': 9999}, token)
    check('TC8.1', '拒绝并提示余额不足/超过应收', r8.get('success') is False
          and ('余额' in str(r8.get('message'))), str(r8)[:300])
    bal8 = one('SELECT CONCAT(IFNULL(cash_balance,0),\'|\',IFNULL(bonus_balance,0)) '
               'FROM lc_member_wallet WHERE id=%d' % wid)
    check('TC8.2', '钱包余额未被动过', bal8 == '0.00|70.50', bal8)
    check('TC8.3', '券 B 仍 AVAILABLE 未被核销',
          one('SELECT status FROM lc_coupon_record WHERE id=%d' % rid8) == 'AVAILABLE')

    # ============ TC9 负数余额 ============
    print('\n===== TC9 负数余额抵扣 =====')
    st, r9 = api('/ai/confirm', {'draftId': d8, 'finalConfirm': True, 'pickupMethod': 'STORE_PICKUP',
                                 'paymentMethod': 'BALANCE', 'balanceAmount': -10}, token)
    check('TC9.1', '拒绝负数抵扣', r9.get('success') is False, str(r9)[:300])

    # ============ TC10 全额抵扣 → PAID 不出码 ============
    print('\n===== TC10 券+余额全额抵扣 120.50 =====')
    d10 = make_draft(120.50)
    st, r10 = api('/ai/confirm', {'draftId': d10, 'finalConfirm': True, 'pickupMethod': 'STORE_PICKUP',
                                  'paymentMethod': 'BALANCE', 'couponRecordId': rid8,
                                  'balanceAmount': 70.50}, token)
    check('TC10.1', '确认成功且标记 paidByDeduction',
          r10.get('success') is True and r10.get('paidByDeduction') is True, str(r10)[:400])
    check('TC10.2', 'payableAmount=0 且不出付款码',
          r10.get('payableAmount') is not None and float(r10.get('payableAmount')) == 0.0
          and not r10.get('codeUrl'), str(r10)[:300])
    oid10 = int(r10.get('orderId') or 0)
    st10 = one('SELECT CONCAT(status,\'|\',IFNULL(payment_method,\'-\'),\'|\','
               'IF(pay_time IS NULL,0,1)) FROM lc_spectacle_order WHERE id=%d' % oid10)
    check('TC10.3', '配镜单 status=PAID、payment_method=COMBINED、pay_time 已写',
          st10 == 'PAID|COMBINED|1', st10)
    st_o = one('SELECT status FROM lc_order WHERE order_no=\'%s\'' % r10.get('orderNo'))
    check('TC10.4', '前台单 lc_order 同步 PAID（不出现两套账）', st_o == 'PAID', st_o)
    check('TC10.5', '全额抵扣不产生 payment_record',
          one('SELECT COUNT(*) FROM lc_payment_record WHERE order_id=%d' % oid10) == '0')
    bal10 = one('SELECT bonus_balance FROM lc_member_wallet WHERE id=%d' % wid)
    check('TC10.6', '余额清零（70.50-70.50）', bal10 == '0.00', bal10)

    # ============ TC11 别人的券不能用 ============
    print('\n===== TC11 用别人的券 =====')
    cid11, rid11 = mk_coupon_record(member_id=OTHER_MEMBER_ID, amount=50, title='T7券C-他人')
    d11 = make_draft(500)
    st, r11 = api('/ai/confirm', {'draftId': d11, 'finalConfirm': True, 'pickupMethod': 'STORE_PICKUP',
                                  'paymentMethod': 'WECHAT', 'couponRecordId': rid11}, token)
    check('TC11.1', '拒绝他店/他人的券', r11.get('success') is False
          and ('不属于' in str(r11.get('message'))), str(r11)[:300])
    check('TC11.2', '该券仍 AVAILABLE',
          one('SELECT status FROM lc_coupon_record WHERE id=%d' % rid11) == 'AVAILABLE')

    # ============ TC12 折扣券不支持系统抵扣 ============
    print('\n===== TC12 折扣券（算不准面额）必须拒绝系统抵扣 =====')
    cid12 = ins("INSERT INTO lc_coupon (store_id,title,coupon_type,discount_rate,threshold_amount,"
                "total_quantity,issued_quantity,used_quantity,limit_per_person,status,channel,"
                "applicable_scope,stack_rule,refund_rule,start_time,end_time,created_at,updated_at) "
                "VALUES (1,'T7折扣券','DISCOUNT',0.80,0,100,1,0,1,'ACTIVE','ALL','ALL',"
                "'EXCLUSIVE','NO_RETURN',NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 1 DAY,NOW(),NOW())")
    rid12 = ins("INSERT INTO lc_coupon_record (coupon_id,member_id,store_id,status,claimed_at) "
                "VALUES (%d,%d,1,'AVAILABLE',NOW())" % (cid12, MEMBER_ID))
    d12 = make_draft(500)
    st, r12 = api('/ai/confirm', {'draftId': d12, 'finalConfirm': True, 'pickupMethod': 'STORE_PICKUP',
                                  'paymentMethod': 'WECHAT', 'couponRecordId': rid12}, token)
    check('TC12.1', '折扣券拒绝系统抵扣并说明线下处理', r12.get('success') is False
          and ('不支持系统自动抵扣' in str(r12.get('message'))), str(r12)[:300])

    # ============ 清理 ============
    print('\n===== 清理测试数据（按显式 id 精确删除，绝不按区间） =====')
    # 只删本脚本自己造出来的主键，一条不多、一条不少。
    # 为什么不用「id > 基线」：生产是多会话共享的，测试期间可能有真实订单/草稿落库，
    # 区间删除会连它们一起删掉（2026-10-22 已发生过一次误删 3 行历史明细，见规矩 143）。
    def inlist(ids):
        vals = [str(int(i)) for i in ids if i]
        return ','.join(vals) if vals else '0'

    draft_ids = [d1, d7, d8, d10, d11, d12]
    coupon_ids = [cid1, cid8, cid11, cid12]
    cprec_ids = [rid1, rid8, rid11, rid12]
    order_ids = [oid, oid10]
    order_nos = [n for n in (r2.get('orderNo'), r10.get('orderNo')) if n]

    site_ids = []
    if order_nos:
        nos = ','.join("'%s'" % n for n in order_nos)
        site_ids = [int(x) for x in sql('SELECT id FROM lc_order WHERE order_no IN (%s)' % nos).splitlines() if x.strip()]
    if site_ids:
        sql('DELETE FROM lc_order_item WHERE order_id IN (%s)' % inlist(site_ids))
        sql('DELETE FROM lc_order WHERE id IN (%s)' % inlist(site_ids))
    sql('DELETE FROM lc_payment_record WHERE order_id IN (%s)' % inlist(order_ids))
    sql('DELETE FROM lc_wallet_transaction WHERE source_order_id IN (%s)' % inlist(order_ids))
    sql('DELETE FROM lc_spectacle_order WHERE id IN (%s)' % inlist(order_ids))
    sql('DELETE FROM lc_coupon_record WHERE id IN (%s)' % inlist(cprec_ids))
    sql('DELETE FROM lc_coupon WHERE id IN (%s)' % inlist(coupon_ids))
    sql('DELETE FROM lc_member_wallet WHERE id IN (%s)' % inlist([wid]))
    sql('DELETE FROM ai_sales_agent_order_draft WHERE id IN (%s)' % inlist(draft_ids))
    print('  已删除：草稿 %s / 券 %s / 领券 %s / 订单 %s' % (draft_ids, coupon_ids, cprec_ids, order_ids))

    left = (int(one('SELECT COUNT(*) FROM ai_sales_agent_order_draft WHERE id IN (%s)' % inlist(draft_ids)))
            + int(one('SELECT COUNT(*) FROM lc_coupon_record WHERE id IN (%s)' % inlist(cprec_ids)))
            + int(one('SELECT COUNT(*) FROM lc_coupon WHERE id IN (%s)' % inlist(coupon_ids)))
            + int(one('SELECT COUNT(*) FROM lc_member_wallet WHERE id IN (%s)' % inlist([wid])))
            + int(one('SELECT COUNT(*) FROM lc_spectacle_order WHERE id IN (%s)' % inlist(order_ids)))
            + int(one('SELECT COUNT(*) FROM lc_wallet_transaction WHERE source_order_id IN (%s)'
                      % inlist(order_ids))))
    check('CL0', '本次造的数据全部删除（残留 0 行）', left == 0, 'left=%s' % left)

    after = {
        'draft': int(one('SELECT COUNT(*) FROM ai_sales_agent_order_draft')),
        'wallet': int(one('SELECT COUNT(*) FROM lc_member_wallet')),
        'cprec': int(one('SELECT COUNT(*) FROM lc_coupon_record')),
    }
    check('CL1', '草稿数回到基线', after['draft'] == base['draft'], '%s vs %s' % (after['draft'], base['draft']))
    check('CL2', '钱包回到 0 行', after['wallet'] == 0, after['wallet'])
    check('CL3', '领券记录回到 0 行', after['cprec'] == 0, after['cprec'])

    total = len(RESULT)
    bad = [r for r in RESULT if not r['ok']]
    print('\n===== 汇总：%d/%d 通过 =====' % (total - len(bad), total))
    for r in bad:
        print('  FAIL %s %s | %s' % (r['tc'], r['name'], r['detail']))
    with open('/root/_app_test_t7_result.json', 'w', encoding='utf-8') as f:
        json.dump(RESULT, f, ensure_ascii=False, indent=1)
    print('  结果已写 /root/_app_test_t7_result.json')


if __name__ == '__main__':
    main()
