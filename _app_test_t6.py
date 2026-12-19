#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""T6 验证：订单明细读端兜底（配镜单查不到 → 按同号 lc_order 兜底）

背景：明细外键两条链路语义不同（手动开单挂配镜单 id，AI 开单/部分历史链路挂同号 lc_order.id），
App 详情/发货拣货只用配镜单 id 查 → 11 个历史订单明细为空。已加读端兜底。
本脚本只读，不写库。
"""
import subprocess, json, sys, urllib.request

API = 'http://127.0.0.1:8090'
DBUSER, DB = 'lenscabin_com', 'lenscabin_com'
PWQ = subprocess.run(['bash', '-c', 'sed -n "1p" /root/mysql_pw_20261022.txt | sed "s/.*: //"'],
                     capture_output=True, text=True).stdout.strip()

results = []
def check(name, ok, detail=''):
    results.append({'name': name, 'ok': bool(ok), 'detail': str(detail)[:300]})
    print('  %s %-52s %s' % ('PASS' if ok else 'FAIL', name, str(detail)[:160]))

def sql(q):
    p = subprocess.run(['mysql', '-u' + DBUSER, '-p' + PWQ, '-h', '127.0.0.1', DB, '-N', '-B', '-e', q],
                       capture_output=True, text=True)
    return p.stdout.strip()

def login():
    req = urllib.request.Request(API + '/merchant/api/app/login',
        data=json.dumps({'username': 'li', 'password': '123123'}).encode(),
        headers={'Content-Type': 'application/json', 'Accept': 'application/json'})
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read().decode()).get('token')

def api(path, token):
    req = urllib.request.Request(API + path, headers={'Accept': 'application/json',
                                                     'Authorization': 'Bearer ' + token})
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read().decode())

print('=' * 78)
print('T6 订单明细读端兜底验证')
print('=' * 78)

token = login()
check('登录', bool(token), 'len=%d' % len(token or ''))

# 目标：明细挂在同号 lc_order.id 的配镜单（修复前 items 为空）
targets = sql("""
SELECT s.id FROM lc_spectacle_order s
WHERE EXISTS (SELECT 1 FROM lc_order o WHERE o.order_no=s.order_no)
HAVING (SELECT COUNT(*) FROM lc_order_item WHERE order_id=s.id)=0
   AND (SELECT COUNT(*) FROM lc_order_item oi JOIN lc_order o ON o.id=oi.order_id WHERE o.order_no=s.order_no)>0
ORDER BY s.id DESC
""").split('\n')
targets = [t for t in targets if t.strip()]
print('\n[1] 修复目标订单（明细挂同号 lc_order）：%d 个 -> %s' % (len(targets), targets))
ok_cnt = 0
for so_id in targets:
    try:
        r = api('/merchant/api/app/orders?id=%s&withItems=true' % so_id, token)
        lst = (r.get('list') or (r.get('data') or {}).get('list') or [])
        items = lst[0].get('items') if lst else None
        n = len(items or [])
        if n > 0:
            ok_cnt += 1
            print('    so_id=%-4s items=%d  %s' % (so_id, n, [i.get('frameName') or i.get('lensName') for i in items][:3]))
        else:
            print('    so_id=%-4s items=0  ← 仍为空' % so_id)
    except Exception as e:
        print('    so_id=%-4s 请求异常 %s' % (so_id, repr(e)[:100]))
check('★ 全部目标订单明细可查（修复前全为空）', ok_cnt == len(targets), '%d/%d 有明细' % (ok_cnt, len(targets)))

# 回归：明细本来就挂配镜单 id 的订单，必须照常可查
normal = sql("SELECT DISTINCT order_id FROM lc_order_item WHERE order_id IN (SELECT id FROM lc_spectacle_order) "
             "ORDER BY order_id DESC LIMIT 5").split('\n')
normal = [x for x in normal if x.strip()]
print('\n[2] 回归：明细本就挂配镜单 id 的订单 %s' % normal)
reg_ok = 0
for so_id in normal:
    try:
        r = api('/merchant/api/app/orders?id=%s&withItems=true' % so_id, token)
        lst = (r.get('list') or [])
        n = len((lst[0].get('items') if lst else []) or [])
        if n > 0:
            reg_ok += 1
        print('    so_id=%-4s items=%d' % (so_id, n))
    except Exception as e:
        print('    so_id=%-4s 请求异常 %s' % (so_id, repr(e)[:80]))
check('回归：正常订单明细仍可查（无退化）', reg_ok == len(normal), '%d/%d' % (reg_ok, len(normal)))

# 不带 withItems 时不应有 items 字段（保持原契约）
r = api('/merchant/api/app/orders?id=%s' % (targets[0] if targets else '1'), token)
lst = r.get('list') or []
check('契约：不带 withItems 不返回 items 字段', bool(lst) and 'items' not in lst[0],
      'keys=%s' % (list(lst[0].keys())[:8] if lst else 'no list'))

print('\nT6 结果: %d/%d 通过' % (sum(1 for x in results if x['ok']), len(results)))
with open('/root/_app_test_t6.json', 'w', encoding='utf-8') as f:
    json.dump({'results': results}, f, ensure_ascii=False, indent=1)
sys.exit(0 if all(x['ok'] for x in results) else 1)
