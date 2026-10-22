#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
money 链路契约校验（只读，跑在生产服务器上）
用法: python3 _money_contract_check.py   （DB 密码从 /root/mysql_pw_20261022.txt 读）
三条链路:
  A. token 扣费链（试戴/营销/GEO）: lc_store_quota_model + lc_quota_consumption
  B. 开单收款链: ai_sales_agent_order_draft + lc_spectacle_order
  C. 支付流水链: lc_payment_record + lc_spectacle_order
每条契约输出 PASS/FAIL + 证据。全程只读，不改任何数据。
"""
import subprocess, sys

def q(sql):
    r = subprocess.run(
        ['mysql', '-ulenscabin_com', '-p' + PW, 'lenscabin_com', '-N', '-B', '-e', sql],
        capture_output=True, text=True)
    if r.returncode != 0 and 'Using a password' not in r.stderr:
        print('SQL_FAIL:', sql[:80], r.stderr[:200])
    return [line.split('\t') for line in r.stdout.strip().split('\n') if line]

def check(cid, name, ok, evidence):
    print('[%s] %s %s | %s' % ('PASS' if ok else 'FAIL', cid, name, evidence))
    return ok

PW = None
for line in open('/root/mysql_pw_20261022.txt'):
    if line.startswith('lenscabin_com'):
        PW = line.split(':')[-1].strip()
if not PW:
    sys.exit('读不到 DB 密码')

results = []
print('=== A. token 扣费链 ===')
rows = q("SELECT COALESCE(MIN(balance),0), SUM(balance<0) FROM lc_store_quota_model")
mn, neg = int(rows[0][0]), int(rows[0][1])
results.append(check('A1', '余额恒不为负', neg == 0, f'min_balance={mn} neg_rows={neg}'))

rows = q("""SELECT COUNT(*) FROM lc_store_quota_model
            WHERE balance <> total_recharged - total_consumed""")
bad = int(rows[0][0])
results.append(check('A2', 'balance = total_recharged - total_consumed（逐店）', bad == 0, f'violation_rows={bad}'))

rows = q("""SELECT (SELECT SUM(model_tokens) FROM lc_quota_consumption
                   WHERE agent_type<>'SYSTEM_RECHARGE'),
                  (SELECT SUM(total_consumed) FROM lc_store_quota_model)""")
flows, ledger = int(rows[0][0] or 0), int(rows[0][1] or 0)
results.append(check('A3', '台账消耗 <= 流水消耗（台账含10-13初始化基线，差额=6796 已知口径差）',
                     ledger <= flows, f'ledger={ledger} flows={flows} baseline_diff={flows-ledger}'))

print('=== B. 开单收款链 ===')
rows = q("""SELECT COUNT(*) FROM ai_sales_agent_order_draft d
            WHERE d.draft_status IN ('CONFIRMED','PAID')
              AND (d.formal_order_id IS NULL
                   OR NOT EXISTS (SELECT 1 FROM lc_spectacle_order o WHERE o.id=d.formal_order_id))""")
bad = int(rows[0][0])
results.append(check('B1', 'CONFIRMED/PAID 草稿必有真实订单', bad == 0, f'violation_rows={bad}'))

rows = q("""SELECT COUNT(*) FROM ai_sales_agent_order_draft d JOIN lc_spectacle_order o ON o.id=d.formal_order_id
            WHERE d.draft_status IN ('CONFIRMED','PAID')
              AND (o.actual_pay_amount IS NULL OR o.actual_pay_amount <> d.total_amount)""")
bad = int(rows[0][0])
results.append(check('B2', '订单实收 = 草稿总额（AI 单不打折时实收=原额）', bad == 0, f'violation_rows={bad}'))

rows = q("""SELECT COUNT(*) FROM ai_sales_agent_order_draft d JOIN lc_spectacle_order o ON o.id=d.formal_order_id
            WHERE (d.draft_status='PAID' AND o.status<>'PAID')
               OR (d.draft_status='CONFIRMED' AND o.status='PAID')""")
bad = int(rows[0][0])
results.append(check('B3', '草稿 PAID 与订单 PAID 双向一致', bad == 0, f'violation_rows={bad}'))

rows = q("""SELECT COUNT(*) FROM ai_sales_agent_order_draft d
            WHERE d.draft_status IN ('CONFIRMED','PAID')
              AND (d.pay_qr_code IS NULL OR d.pay_qr_code='')""")
bad = int(rows[0][0])
results.append(check('B4', '已确认草稿必有付款码（闭环后新单）', bad == 0, f'violation_rows={bad}'))

print('=== C. 支付流水链（仅现行 AI 链路 M<orderId>_ 格式；MP*/PAY-* 为历史遗留另册） ===')
AI_NO = "p.out_trade_no REGEXP '^M[0-9]+_'"
rows = q(f"""SELECT COUNT(*) FROM lc_payment_record p
            WHERE {AI_NO}
              AND NOT EXISTS (SELECT 1 FROM lc_spectacle_order o
                              WHERE o.id = CAST(SUBSTRING(p.out_trade_no,2,LOCATE('_',p.out_trade_no)-2) AS UNSIGNED))""")
bad = int(rows[0][0])
results.append(check('C1', 'AI 流水 out_trade_no 可回溯订单', bad == 0, f'violation_rows={bad}'))

rows = q(f"""SELECT COUNT(*) FROM lc_payment_record p JOIN lc_spectacle_order o ON o.id=p.order_id
            WHERE {AI_NO} AND p.status='PAID' AND p.amount <> o.actual_pay_amount""")
bad = int(rows[0][0])
results.append(check('C2', 'PAID 流水金额 = 订单实收', bad == 0, f'violation_rows={bad}'))

rows = q(f"""SELECT COUNT(*) FROM lc_payment_record p JOIN lc_spectacle_order o ON o.id=p.order_id
            WHERE {AI_NO} AND p.status='PAID' AND o.status IN ('PENDING','CANCELLED')""")
bad = int(rows[0][0])
results.append(check('C3', 'PAID 流水的订单已脱离待支付（生命周期允许推进到加工/发货）', bad == 0, f'violation_rows={bad}'))

rows = q("""SELECT COUNT(*) FROM lc_spectacle_order o
            WHERE o.status='PAID' AND o.notes LIKE 'AI 草稿%'
              AND NOT EXISTS (SELECT 1 FROM lc_payment_record p WHERE p.order_id=o.id AND p.status='PAID')""")
bad = int(rows[0][0])
results.append(check('C4', 'PAID 的 AI 订单必有 PAID 流水', bad == 0, f'violation_rows={bad}'))

fails = sum(1 for r in results if not r)
print('=== 汇总: %d 项契约, %d FAIL ===' % (len(results), fails))
sys.exit(1 if fails else 0)
