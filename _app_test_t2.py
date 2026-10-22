#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""店员端 App 完整测试 T2：AI 开单两段式（接口层 + UI 弹层）

设计原则：不依赖 LLM 识别（提高确定性）——草稿直接落库，只测「确认/预检/建单」这段确定性逻辑。
用例表：
  TC1  Stage1 预检：套餐命中（LC-001+LC-003 → 套餐A 450，省36）
  TC2  Stage2 建单：total=450 actual=418 discount=32，明细2行，confirmed_by/at 落库，双写 lc_order
  TC3  幂等：同草稿重按 → retried + 同单号，不新建
  TC4  代发货无地址：Stage1 missing 含收货地址；Stage2 必须被拒
  TC5  代发货有地址：Stage2 通过，fulfillment_type=delivery，地址落库
  TC6  未匹配编码 LC-999：unmatchedCodes 命中，不阻塞建单
  TC7  缺手机号：Stage1 missing 含手机号；Stage2 必须被拒
  TC8  多数量同款（LC-001 x2）：不命中套餐（allQtyOne=false），goodsTotal=576 —— 少收漏洞回归
  TC9  无 token：401
  TC10 券/余额只读展示：member 命中、可用券 1 张、available=170.50
  TC11 UI：showPreviewSheet 正常单渲染（缺项区/商品明细/套餐/券/余额/取镜radio/确认按钮）
  TC12 UI：代发货无地址 → 确认按钮禁用 + 缺项红字
  TC13 UI：doFinalConfirm 前端预校验拦地址缺失（不发请求）

用法: python3 _app_test_t2.py
"""
import json
import os
import subprocess
import sys
import time

import requests

BASE = 'https://lenscabin.com'
API = BASE + '/merchant/api/app'
CHROME = '/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome'
PW_FILE = '/root/mysql_pw_20261022.txt'
DB = 'lenscabin_com'
DBUSER = 'lenscabin_com'

RESULT = []


# ---------------- MySQL helpers ----------------
def mysql_pw():
    with open(PW_FILE, 'r', encoding='utf-8') as f:
        lines = f.read().splitlines()
    # 行1: "lenscabin_com@localhost 与 lenscabin_com@127.0.0.1: <密码>"
    return lines[0].split(': ')[-1].strip()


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
    """执行 INSERT 并返回自增 id"""
    env = dict(os.environ, MYSQL_PWD=mysql_pw())
    p = subprocess.run(['mysql', '-u' + DBUSER, db, '-N', '-B', '-e', q + '; SELECT LAST_INSERT_ID();'],
                       env=env, capture_output=True, text=True, timeout=60)
    if p.returncode != 0:
        raise RuntimeError('INSERT 失败: %s\n%s' % (q[:200], p.stderr[:500]))
    return int(p.stdout.strip().splitlines()[-1])


# ---------------- HTTP helper ----------------
def api(path, body=None, token=None, method='POST', timeout=40):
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


# ---------------- 断言 ----------------
def check(tc, name, cond, detail=''):
    ok = bool(cond)
    RESULT.append({'tc': tc, 'name': name, 'ok': ok, 'detail': str(detail)[:400]})
    print('  %s %-52s %s' % ('PASS' if ok else 'FAIL', name, '' if ok else detail))
    return ok


# ---------------- 造数据 ----------------
RX = ('{"rightSph":"-2.00","rightCyl":"-0.50","rightAxis":"175","leftSph":"-1.75",'
      '"leftCyl":"-0.25","leftAxis":"5","pd":"62"}')


def make_draft(name='测试顾客', phone='13800138003', items='[{"code":"LC-001","qty":1},{"code":"LC-003","qty":1}]',
               total=418, pickup='STORE_PICKUP', addr='', prescription=RX,
               frame_name='黑金系列复古圆框眼镜', lens_name='1.67防蓝光近视镜片'):
    q = ("INSERT INTO ai_sales_agent_order_draft "
         "(store_id,factory_id,agent_type,draft_status,customer_name,customer_phone,prescription,"
         "frame_name,lens_name,frame_price,lens_price,total_amount,guide_id,guide_name,"
         "items_json,pickup_method,shipping_address,payment_method) VALUES "
         "(1,1,'ORDER_ASSIST','PENDING','%s','%s','%s','%s','%s',288,198,%s,4,'李导购',"
         "'%s','%s','%s','WECHAT')") % (
        name, phone, prescription, frame_name, lens_name, total,
        items.replace("'", "''"), pickup, addr)
    return ins(q)


def main():
    if hasattr(requests, 'packages'):
        try:
            import urllib3
            urllib3.disable_warnings()
        except Exception:
            pass

    print('===== 基线快照 =====')
    base = {
        'draft': int(one('SELECT COUNT(*) FROM ai_sales_agent_order_draft')),
        'so': int(one('SELECT COUNT(*) FROM lc_spectacle_order')),
        'so_max': int(one('SELECT IFNULL(MAX(id),0) FROM lc_spectacle_order')),
        'o': int(one('SELECT COUNT(*) FROM lc_order')),
        'o_max': int(one('SELECT IFNULL(MAX(id),0) FROM lc_order')),
        'items': int(one('SELECT COUNT(*) FROM lc_order_item')),
        'wallet': int(one('SELECT COUNT(*) FROM lc_member_wallet')),
        'cprec': int(one('SELECT COUNT(*) FROM lc_coupon_record')),
        'pay_max': int(one('SELECT IFNULL(MAX(id),0) FROM lc_payment_record')),
        'draft_max': int(one('SELECT IFNULL(MAX(id),0) FROM ai_sales_agent_order_draft')),
    }
    print(' ', base)
    created = {'drafts': [], 'coupons': [], 'wallets': [], 'cprecs': []}

    try:
        # ---------- 造测试券 + 钱包（覆盖 TC10）----------
        cid = ins("INSERT INTO lc_coupon (applicable_scope,channel,coupon_type,coupon_no,discount_amount,"
                  "limit_per_person,refund_rule,stack_rule,status,store_id,threshold_amount,title,"
                  "total_quantity,used_quantity,issued_quantity) VALUES "
                  "('ALL','ALL','FULL_REDUCTION','CPN_TEST_T2_%d',50,1,'NO_RETURN','EXCLUSIVE','ACTIVE',1,"
                  "300,'【T2测试】满300减50',50,0,1)" % int(time.time()))
        created['coupons'].append(cid)
        cprec = ins("INSERT INTO lc_coupon_record (claimed_at,coupon_id,member_id,status,store_id,used_amount) "
                    "VALUES (NOW(),%d,3,'AVAILABLE',1,0)" % cid)
        created['cprecs'].append(cprec)
        wid = ins("INSERT INTO lc_member_wallet (member_id,store_id,cash_balance,bonus_balance,frozen_balance) "
                  "VALUES (3,1,155.50,20.00,5.00)")
        created['wallets'].append(wid)
        print('  测试券 id=%s record=%s wallet=%s' % (cid, cprec, wid))

        # ---------- 登录 ----------
        print('\n===== 登录取 token =====')
        st, login = api('/login', {'username': 'li', 'password': '123123'})
        token = login.get('token')
        check('T0', '登录 li/123123 返回 success+token',
              st == 200 and login.get('success') and token, 'status=%s resp=%s' % (st, str(login)[:200]))
        if not token:
            raise SystemExit('登录失败，终止')

        # ================= TC1: Stage1 套餐预检 =================
        print('\n===== TC1 Stage1 预检（套餐命中）=====')
        d1 = make_draft()
        created['drafts'].append(d1)
        st, r1 = api('/ai/confirm', {'draftId': d1}, token)
        print('  draft=%s status=%s' % (d1, st))
        check('TC1', 'HTTP 200 + needConfirm=true', st == 200 and r1.get('needConfirm') is True,
              'status=%s resp=%s' % (st, str(r1)[:250]))
        check('TC1', 'missing 为空（姓名/手机/处方/商品/实收齐备）', r1.get('missing') == [],
              'missing=%s' % r1.get('missing'))
        items = r1.get('items') or []
        check('TC1', 'items 解析出 2 件商品', len(items) == 2, 'items=%s' % items)
        codes = sorted([str(i.get('code')) for i in items])
        check('TC1', '编码命中 LC-001/LC-003', codes == ['LC-001', 'LC-003'], 'codes=%s' % codes)
        pkg = r1.get('package') or {}
        check('TC1', '套餐命中 id=1 价格450', pkg.get('id') == 1 and float(pkg.get('price') or 0) == 450.0,
              'package=%s' % pkg)
        check('TC1', '套餐省 36（486-450）', float(pkg.get('saving') or 0) == 36.0, 'saving=%s' % pkg.get('saving'))
        check('TC1', 'goodsTotal=450（套餐价优先）', float(r1.get('goodsTotal') or 0) == 450.0,
              'goodsTotal=%s' % r1.get('goodsTotal'))
        check('TC1', 'declaredAmount=418', float(r1.get('declaredAmount') or 0) == 418.0,
              'declared=%s' % r1.get('declaredAmount'))
        # 镜架没有折射率/度数范围 → spec 为 None 是正确行为；只要求镜片必须有 spec
        lens_items = [i for i in items if str(i.get('type')) == 'LENS']
        spec_ok = bool(lens_items) and all(i.get('spec') for i in lens_items)
        check('TC1', '镜片明细带 spec（折射率/度数范围）', spec_ok, 'items=%s' % items)
        check('TC1', '明细带 discountable 字段',
              all('discountable' in i for i in items), 'items=%s' % items)
        check('TC1', '镜架 spec 为空（无折射率数据源，不猜）',
              all(not i.get('spec') for i in items if str(i.get('type')) == 'FRAME'),
              'items=%s' % items)
        check('TC1', '预检不建单（配镜单数未变）',
              int(one('SELECT COUNT(*) FROM lc_spectacle_order')) == base['so'],
              'now=%s base=%s' % (one('SELECT COUNT(*) FROM lc_spectacle_order'), base['so']))

        # ================= TC2: Stage2 建单 =================
        print('\n===== TC2 Stage2 整单确认（建单落库）=====')
        st, r2 = api('/ai/confirm', {'draftId': d1, 'finalConfirm': True,
                                     'pickupMethod': 'STORE_PICKUP', 'paymentMethod': 'WECHAT',
                                     'packageId': 1}, token)
        print('  status=%s resp=%s' % (st, json.dumps(r2, ensure_ascii=False)[:400]))
        check('TC2', 'HTTP 200 + success', st == 200 and r2.get('success'), 'status=%s resp=%s' % (st, str(r2)[:300]))
        order_id = r2.get('orderId') or r2.get('id')
        check('TC2', '返回新订单 id', bool(order_id), 'resp keys=%s' % list(r2.keys()))
        if order_id:
            row = sql("SELECT total_amount,actual_pay_amount,discount_amount,order_no FROM lc_spectacle_order WHERE id=%d" % int(order_id))
            parts = row.split('\t') if row else ['', '', '', '']
            check('TC2', '配镜单 total=450', float(parts[0] or 0) == 450.0, 'total=%s' % parts[0])
            check('TC2', '配镜单 actual=418（实收权威）', float(parts[1] or 0) == 418.0, 'actual=%s' % parts[1])
            check('TC2', '配镜单 discount=32（450-418）', float(parts[2] or 0) == 32.0, 'discount=%s' % parts[2])
            order_no = parts[3] if len(parts) > 3 else ''
            site = sql("SELECT id,fulfillment_type,total_amount,discount_amount FROM lc_order WHERE order_no='%s'" % order_no)
            check('TC2', '双写 lc_order（同号）', bool(site), 'order_no=%s site=%r' % (order_no, site))
            if site:
                sp = site.split('\t')
                site_id = int(sp[0])
                check('TC2', 'lc_order.fulfillment_type=self_pickup', sp[1] == 'self_pickup', 'ft=%s' % sp[1])
                check('TC2', 'lc_order.total=450 / discount=32',
                      float(sp[2] or 0) == 450.0 and float(sp[3] or 0) == 32.0,
                      'total=%s discount=%s' % (sp[2], sp[3]))
                itemsql = sql("SELECT COUNT(*),GROUP_CONCAT(CONCAT(IFNULL(frame_name,''),IFNULL(lens_name,''),'/',quantity,'/',price,'/',IFNULL(spec,'-'),'/',is_discountable)) "
                              "FROM lc_order_item WHERE order_id=%d" % site_id)
                cnt = itemsql.split('\t')[0] if itemsql else '0'
                check('TC2', '明细行 2 条挂 lc_order.id', cnt == '2', 'rows=%s detail=%s' % (cnt, itemsql[:250]))
                check('TC2', '明细 is_discountable 全 1', itemsql.count('/1') >= 2 or itemsql.rstrip().endswith('1'),
                      'detail=%s' % itemsql[:250])
            dr = sql("SELECT draft_status,confirmed_by,confirmed_at IS NOT NULL,package_id,items_json IS NOT NULL "
                     "FROM ai_sales_agent_order_draft WHERE id=%d" % d1)
            dp = dr.split('\t') if dr else [''] * 5
            check('TC2', '草稿置 CONFIRMED', dp[0] == 'CONFIRMED', 'status=%s' % dp[0])
            check('TC2', '草稿 confirmed_by=4（李导购）', dp[1] == '4', 'confirmed_by=%s' % dp[1])
            check('TC2', '草稿 confirmed_at 已写', dp[2] == '1', 'notnull=%s' % dp[2])
            check('TC2', '草稿 package_id 回写 1', dp[3] == '1', 'package_id=%s' % dp[3])

        # ================= TC3: 幂等 =================
        print('\n===== TC3 幂等重按 =====')
        so_before = int(one('SELECT COUNT(*) FROM lc_spectacle_order'))
        st, r3 = api('/ai/confirm', {'draftId': d1, 'finalConfirm': True,
                                     'pickupMethod': 'STORE_PICKUP', 'paymentMethod': 'WECHAT',
                                     'packageId': 1}, token)
        so_after = int(one('SELECT COUNT(*) FROM lc_spectacle_order'))
        check('TC3', '重按返回 200', st == 200, 'status=%s' % st)
        check('TC3', '不新建配镜单（数量不变）', so_before == so_after, '%s -> %s' % (so_before, so_after))
        body = json.dumps(r3, ensure_ascii=False)
        check('TC3', '响应标记已处理（retried/alreadyPaid/CONFIRMED 之一）',
              any(k in body for k in ('retried', 'alreadyPaid', 'already', 'CONFIRMED')), body[:300])

        # ================= TC4: 代发货无地址 =================
        print('\n===== TC4 代发货无地址（必须拦）=====')
        d4 = make_draft(name='测试代发', phone='13900139004', pickup='AGENT_DELIVERY', addr='')
        created['drafts'].append(d4)
        st, r4 = api('/ai/confirm', {'draftId': d4, 'pickupMethod': 'AGENT_DELIVERY'}, token)
        miss4 = r4.get('missing') or []
        check('TC4', 'Stage1 missing 含收货地址',
              any('收货地址' in str(m) for m in miss4), 'missing=%s' % miss4)
        st4b, r4b = api('/ai/confirm', {'draftId': d4, 'finalConfirm': True,
                                        'pickupMethod': 'AGENT_DELIVERY', 'shippingAddress': '',
                                        'paymentMethod': 'WECHAT', 'packageId': 1}, token)
        rej = (not r4b.get('success')) or bool(r4b.get('error')) or bool(r4b.get('missing'))
        check('TC4', 'Stage2 被拒（不建单）', rej, 'status=%s resp=%s' % (st4b, str(r4b)[:300]))
        so_cnt = int(one('SELECT COUNT(*) FROM lc_spectacle_order'))
        check('TC4', '被拒后配镜单数未增', so_cnt == (base['so'] + 1), 'now=%s expect=%s' % (so_cnt, base['so'] + 1))
        sql("UPDATE ai_sales_agent_order_draft SET draft_status='PENDING' WHERE id=%d" % d4)

        # ================= TC5: 代发货有地址 =================
        print('\n===== TC5 代发货有地址（应通过）=====')
        addr5 = '江苏省南京市秦淮区中山南路1号 3栋502 张先生 13800138000'
        st, r5 = api('/ai/confirm', {'draftId': d4, 'finalConfirm': True,
                                     'pickupMethod': 'AGENT_DELIVERY', 'shippingAddress': addr5,
                                     'paymentMethod': 'WECHAT', 'packageId': 1}, token)
        print('  status=%s resp=%s' % (st, json.dumps(r5, ensure_ascii=False)[:350]))
        oid5 = r5.get('orderId') or r5.get('id')
        check('TC5', 'Stage2 建单成功', st == 200 and r5.get('success') and bool(oid5),
              'status=%s resp=%s' % (st, str(r5)[:300]))
        if oid5:
            no5 = one('SELECT order_no FROM lc_spectacle_order WHERE id=%d' % int(oid5))
            s5 = sql("SELECT fulfillment_type,shipping_address FROM lc_order WHERE order_no='%s'" % no5)
            p5 = s5.split('\t') if s5 else ['', '']
            check('TC5', 'fulfillment_type=delivery', p5[0] == 'delivery', 'ft=%s' % p5[0])
            check('TC5', '收货地址落库', bool(p5[1] and '南京' in p5[1]), 'addr=%s' % (p5[1] if len(p5) > 1 else ''))
            d5pick = one("SELECT CONCAT(IFNULL(pickup_method,''),'|',IFNULL(shipping_address,'')) FROM ai_sales_agent_order_draft WHERE id=%d" % d4)
            check('TC5', '草稿回写 pickup/address', 'AGENT_DELIVERY' in d5pick and '南京' in d5pick, d5pick[:200])

        # ================= TC6: 未匹配编码 =================
        print('\n===== TC6 未匹配编码不阻塞 =====')
        d6 = make_draft(name='测试未匹配', phone='13700137005', items='[{"code":"LC-001","qty":1},{"code":"LC-999","qty":1}]')
        created['drafts'].append(d6)
        st, r6 = api('/ai/confirm', {'draftId': d6}, token)
        um = r6.get('unmatchedCodes') or []
        check('TC6', 'unmatchedCodes 含 LC-999', 'LC-999' in [str(x) for x in um], 'unmatched=%s' % um)
        check('TC6', '匹配到的 1 件仍进明细', len(r6.get('items') or []) == 1, 'items=%s' % r6.get('items'))
        check('TC6', '未匹配不构成缺项（不阻塞）',
              not any('商品' in str(m) for m in (r6.get('missing') or [])), 'missing=%s' % r6.get('missing'))
        check('TC6', '无套餐命中（集合不等）', not r6.get('package'), 'package=%s' % r6.get('package'))

        # ================= TC7: 缺手机号 =================
        print('\n===== TC7 缺手机号（必须拦）=====')
        d7 = make_draft(name='测试缺项', phone='')
        created['drafts'].append(d7)
        st, r7 = api('/ai/confirm', {'draftId': d7}, token)
        miss7 = r7.get('missing') or []
        check('TC7', 'Stage1 missing 含手机号', any('手机号' in str(m) for m in miss7), 'missing=%s' % miss7)
        st7b, r7b = api('/ai/confirm', {'draftId': d7, 'finalConfirm': True,
                                        'pickupMethod': 'STORE_PICKUP', 'paymentMethod': 'WECHAT'}, token)
        check('TC7', 'Stage2 被拒', (not r7b.get('success')) or bool(r7b.get('missing')) or bool(r7b.get('error')),
              'status=%s resp=%s' % (st7b, str(r7b)[:300]))

        # ================= TC8: 多数量不享套餐 =================
        print('\n===== TC8 多数量同款不享套餐价（少收漏洞回归）=====')
        d8 = make_draft(name='测试多数量', phone='13600136006', items='[{"code":"LC-001","qty":2}]',
                        total=576, frame_name='黑金系列复古圆框眼镜', lens_name='')
        created['drafts'].append(d8)
        st, r8 = api('/ai/confirm', {'draftId': d8}, token)
        pkg8 = r8.get('package')
        gt8 = float(r8.get('goodsTotal') or 0)
        check('TC8', '不命中套餐（qty=2 ≠ 套餐每件1件）', not pkg8, 'package=%s' % pkg8)
        check('TC8', 'goodsTotal=576（288×2 散件价）', gt8 == 576.0, 'goodsTotal=%s' % gt8)
        check('TC8', 'packageCandidates 为空', not (r8.get('packageCandidates') or []),
              'cands=%s' % r8.get('packageCandidates'))

        # ================= TC9: 无 token =================
        print('\n===== TC9 无 token 鉴权 =====')
        st, r9 = api('/ai/confirm', {'draftId': d1, 'finalConfirm': True}, None)
        check('TC9', '无 token 返回 401/未授权', st == 401 or (not r9.get('success')),
              'status=%s resp=%s' % (st, str(r9)[:200]))

        # ================= TC10: 券/余额展示 =================
        print('\n===== TC10 券/余额只读展示 =====')
        d10 = make_draft(name='王芳', phone='13800138003')
        created['drafts'].append(d10)
        st, r10 = api('/ai/confirm', {'draftId': d10}, token)
        mem = r10.get('member') or {}
        cps = r10.get('coupons') or []
        bal = r10.get('balance') or {}
        check('TC10', '会员命中（王芳 / id=3）', bool(mem) and str(mem.get('name')) == '王芳', 'member=%s' % mem)
        check('TC10', '可用券 1 张（满300减50）', len(cps) == 1 and float(cps[0].get('discountAmount') or 0) == 50.0,
              'coupons=%s' % cps)
        check('TC10', '余额 available=170.50（155.5+20-5）',
              abs(float(bal.get('available') or 0) - 170.50) < 0.01, 'balance=%s' % bal)
        check('TC10', '券/余额只读：未核销未扣款',
              one("SELECT status FROM lc_coupon_record WHERE id=%d" % cprec) == 'AVAILABLE'
              and one("SELECT cash_balance FROM lc_member_wallet WHERE id=%d" % wid) == '155.50',
              'coupon_record/wallet 未变')

        # ================= TC11-TC13: UI 弹层 =================
        print('\n===== TC11-TC13 UI 弹层渲染 =====')
        ui_results = ui_tests(token, r1, r10)
        RESULT.extend(ui_results)

    finally:
        # ---------- 清理 ----------
        print('\n===== 清理测试数据 =====')
        try:
            # 按 id 区间清理（基线 max+1 之后的全是本轮产生）：明细 → 前台单 → 配镜单 → 流水 → 草稿
            sql("DELETE FROM lc_order_item WHERE order_id > %d" % base['o_max'])
            sql("DELETE FROM lc_order WHERE id > %d" % base['o_max'])
            sql("DELETE FROM lc_spectacle_order WHERE id > %d" % base['so_max'])
            sql("DELETE FROM lc_payment_record WHERE id > %d" % base['pay_max'])
            sql("DELETE FROM ai_sales_agent_order_draft WHERE id > %d" % base['draft_max'])
            for x in created['cprecs']:
                sql("DELETE FROM lc_coupon_record WHERE id=%d" % x)
            for x in created['coupons']:
                sql("DELETE FROM lc_coupon WHERE id=%d" % x)
            for x in created['wallets']:
                sql("DELETE FROM lc_member_wallet WHERE id=%d" % x)
            print('  清理完成')

            after = {
                'draft': int(one('SELECT COUNT(*) FROM ai_sales_agent_order_draft')),
                'so': int(one('SELECT COUNT(*) FROM lc_spectacle_order')),
                'o': int(one('SELECT COUNT(*) FROM lc_order')),
                'items': int(one('SELECT COUNT(*) FROM lc_order_item')),
                'wallet': int(one('SELECT COUNT(*) FROM lc_member_wallet')),
                'cprec': int(one('SELECT COUNT(*) FROM lc_coupon_record')),
            }
            print('  基线复原校验: base=%s' % base)
            print('                after=%s' % after)
            same = all(after[k] == base[k] for k in ('draft', 'so', 'o', 'items', 'wallet', 'cprec'))
            check('T99', '测试数据清理后与基线一致', same, 'after=%s base=%s' % (after, base))
        except Exception as e:
            print('  清理异常:', e)

    # ---------- 汇总 ----------
    total = len(RESULT)
    passed = sum(1 for r in RESULT if r['ok'])
    print('\n===== 汇总 =====')
    print('用例断言 %d 条，通过 %d，失败 %d' % (total, passed, total - passed))
    for r in RESULT:
        if not r['ok']:
            print('  FAIL [%s] %s -> %s' % (r['tc'], r['name'], r['detail']))
    with open('/root/_app_test_t2.json', 'w', encoding='utf-8') as f:
        json.dump(RESULT, f, ensure_ascii=False, indent=1)
    print('\n结果: %d/%d 通过' % (passed, total))
    return 0 if passed == total else 1


def ui_tests(token, r_normal, r_member):
    """UI 层：把预检结果注入 showPreviewSheet，断言弹层渲染与门禁。"""
    out = []
    from playwright.sync_api import sync_playwright

    with sync_playwright() as p:
        b = p.chromium.launch(executable_path=CHROME,
                              args=['--no-sandbox', '--no-zygote', '--disable-dev-shm-usage'],
                              headless=True)
        ctx = b.new_context(viewport={'width': 375, 'height': 812}, ignore_https_errors=True)
        pg = ctx.new_page()
        errs = []
        pg.on('pageerror', lambda e: errs.append(str(e)[:200]))
        pg.on('console', lambda m: errs.append('console:' + m.text[:150]) if m.type == 'error' else None)
        pg.goto(BASE + '/storeapp/login.html', wait_until='domcontentloaded', timeout=30000)
        pg.evaluate("t => localStorage.setItem('lc_app_token', t)", token)
        pg.goto(BASE + '/storeapp/chat.html', wait_until='domcontentloaded', timeout=30000)
        pg.wait_for_timeout(1200)

        # --- TC11 正常单渲染 ---
        payload = dict(r_normal)
        payload.update({'needConfirm': True})
        pg.evaluate("d => window.showPreviewSheet(d)", payload)
        pg.wait_for_timeout(900)
        txt = pg.evaluate("() => (document.body.innerText||'').replace(/\\s+/g,' ')")
        has_sheet = pg.evaluate("() => !!document.getElementById('previewOkBtn')")
        checks11 = [
            ('弹层出现（previewOkBtn 存在）', has_sheet, ''),
            ('展示商品明细（商品名+规格+数量）', ('黑金系列复古圆框眼镜' in txt) and ('×1' in txt), txt[:220]),
            ('展示套餐名', '测试套餐A' in txt, txt[:200]),
            ('展示原价 vs 实收', ('450' in txt and '418' in txt), txt[:300]),
            ('展示取镜方式选择', ('取镜方式' in txt), txt[:200]),
        ]
        for name, cond, detail in checks11:
            ok = bool(cond)
            out.append({'tc': 'TC11', 'name': name, 'ok': ok, 'detail': str(detail)[:300]})
            print('  %s %-52s %s' % ('PASS' if ok else 'FAIL', name, '' if ok else detail))
        pg.evaluate("() => window.closePreviewSheet && window.closePreviewSheet()")
        pg.wait_for_timeout(400)

        # --- TC12 代发货无地址 → 按钮禁用 + 缺项红字 ---
        payload2 = json.loads(json.dumps(payload))
        payload2['pickupMethod'] = 'AGENT_DELIVERY'
        payload2['shippingAddress'] = ''
        payload2['missing'] = list(payload2.get('missing') or []) + ['收货地址（代发货必填）']
        pg.evaluate("d => window.showPreviewSheet(d)", payload2)
        pg.wait_for_timeout(800)
        disabled = pg.evaluate("""() => {
            const b = document.getElementById('previewOkBtn');
            if (!b) return 'no-btn';
            const style = getComputedStyle(b);
            return (b.hasAttribute('disabled') || style.pointerEvents === 'none'
                    || style.opacity === '0.5' || b.getAttribute('aria-disabled') === 'true') ? 'disabled' : 'enabled';
        }""")
        txt2 = pg.evaluate("() => (document.body.innerText||'').replace(/\\s+/g,' ')")
        out.append({'tc': 'TC12', 'name': '缺项时确认按钮禁用', 'ok': disabled == 'disabled', 'detail': 'state=%s' % disabled})
        print('  %s %-52s %s' % ('PASS' if disabled == 'disabled' else 'FAIL', '缺项时确认按钮禁用', 'state=' + disabled))
        ok_addr = '收货地址' in txt2
        out.append({'tc': 'TC12', 'name': '缺项红字提示可见', 'ok': ok_addr, 'detail': txt2[:250]})
        print('  %s %-52s %s' % ('PASS' if ok_addr else 'FAIL', '缺项红字提示可见', '' if ok_addr else txt2[:200]))

        # --- TC13 doFinalConfirm 前端预校验：缺项已清空、仅地址缺失 → 必须本地拦截不发请求 ---
        pg.evaluate("() => window.closePreviewSheet && window.closePreviewSheet()")
        pg.wait_for_timeout(300)
        payload3 = json.loads(json.dumps(payload))
        payload3['pickupMethod'] = 'AGENT_DELIVERY'
        payload3['shippingAddress'] = ''
        payload3['missing'] = []          # 缺项清空，只剩地址这一关
        pg.evaluate("d => window.showPreviewSheet(d)", payload3)
        pg.wait_for_timeout(700)
        pg.evaluate("""() => {
            window.__sent = 0;
            const orig = window.fetch;
            window.fetch = function(u, o) {
                if (String(u).indexOf('/ai/confirm') >= 0) { window.__sent++; }
                return orig.apply(this, arguments);
            };
        }""")
        pg.evaluate("() => window.doFinalConfirm && window.doFinalConfirm()")
        # toast 只显示 1400ms（showToastIn 里 setTimeout 置 display:none），
        # innerText 会忽略 display:none 元素 —— 必须在显示窗口内采样，否则假阴性
        pg.wait_for_timeout(600)
        sent = pg.evaluate("() => window.__sent || 0")
        toast = pg.evaluate("() => { const t = document.querySelector('.mini-toast'); "
                            "return t ? (t.textContent || '') + '|display=' + t.style.display : 'no-toast'; }")
        addr_blocked = (sent == 0) and ('收货地址' in toast)
        out.append({'tc': 'TC13', 'name': '代发货无地址时前端拦截且不发送 confirm 请求',
                    'ok': addr_blocked, 'detail': 'sent=%s toast_has_addr=%s' % (sent, '收货地址' in toast)})
        print('  %s %-52s %s' % ('PASS' if addr_blocked else 'FAIL',
                                 '代发货无地址时前端拦截且不发送 confirm 请求',
                                 'sent=%s' % sent))

        out.append({'tc': 'TC11', 'name': 'UI 全程无 JS 报错', 'ok': len(errs) == 0, 'detail': str(errs[:3])})
        print('  %s %-52s %s' % ('PASS' if not errs else 'FAIL', 'UI 全程无 JS 报错', '' if not errs else errs[:3]))

        b.close()
    return out


if __name__ == '__main__':
    sys.exit(main())
