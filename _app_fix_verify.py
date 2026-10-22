#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""P1 修复验证：/app/products 镜架镜片分组 + 手动开单 item_type 落库

验证目标（对应踩坑 2026-10-22-27）：
1. 分组：id=1 黑金/id=9 成镜套餐A/id=14 半框钛架 必须落在 frames；3/6/12 镜片仍落 lenses
2. 落库：选 id=1 真实开一单，lc_order_item.item_type 必须是 FRAME（修复前会是 LENS）
3. 回归：T3 的 TC24（商品搜索/池）+ TC15（order.html 触发搜索）不退化
4. 清理：测试订单/前台单/明细/流水全删，基线复原
"""
import subprocess, json, urllib.request, urllib.error, sys

BASE = 'http://127.0.0.1:8090'
DBUSER = 'lenscabin_com'
DB = 'lenscabin_com'
PWQ = subprocess.run(['bash', '-c', 'sed -n "1p" /root/mysql_pw_20261022.txt | sed "s/.*: //"'],
                     capture_output=True, text=True).stdout.strip()

results = []
def check(group, name, ok, detail=''):
    results.append({'group': group, 'name': name, 'ok': bool(ok), 'detail': str(detail)[:400]})
    print('  %s %-56s %s' % ('PASS' if ok else 'FAIL', name, str(detail)[:200]))

def sql(q):
    p = subprocess.run(['mysql', '-u' + DBUSER, '-p' + PWQ, '-h', '127.0.0.1', DB, '-N', '-B', '-e', q],
                       capture_output=True, text=True)
    out = p.stdout.strip()
    if p.returncode != 0 and 'Warning' not in p.stderr:
        print('    [SQL ERR] %s -> %s' % (q[:100], p.stderr.strip()[:200]))
    return out

def api(path, token=None, body=None, method=None):
    url = BASE + path
    data = None
    headers = {'Accept': 'application/json'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    if body is not None:
        data = json.dumps(body).encode('utf-8')
        headers['Content-Type'] = 'application/json'
    req = urllib.request.Request(url, data=data, headers=headers, method=method or ('POST' if data else 'GET'))
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return r.status, r.read().decode('utf-8', 'replace')
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode('utf-8', 'replace')
    except Exception as e:
        return 0, str(e)

def jload(s):
    try:
        return json.loads(s)
    except Exception:
        return None

print('=' * 78)
print('P1 修复验证：镜架/镜片分组 + 手动开单 item_type 落库')
print('=' * 78)

# ---------- 基线 ----------
base = {
    'so_max': int(sql('SELECT IFNULL(MAX(id),0) FROM lc_spectacle_order') or 0),
    'o_max': int(sql('SELECT IFNULL(MAX(id),0) FROM lc_order') or 0),
    'pay_max': int(sql('SELECT IFNULL(MAX(id),0) FROM lc_payment_record') or 0),
    'items': int(sql('SELECT COUNT(*) FROM lc_order_item') or 0),
    # ★ 明细必须用自增 id 圈定，不能用 order_id 区间：
    #   历史存在「主单已删、明细成孤儿」的行（order_id=107/116 有明细但主单不存在），
    #   按 order_id 区间删会误删历史行（2026-10-22 实证误删 3 行，从备份表恢复）。
    'items_max': int(sql('SELECT IFNULL(MAX(id),0) FROM lc_order_item') or 0),
}
print('\n[基线] so_max=%d o_max=%d pay_max=%d items=%d items_max=%d'
      % (base['so_max'], base['o_max'], base['pay_max'], base['items'], base['items_max']))

# ---------- 登录 ----------
print('\n[0] 登录')
st, txt = api('/merchant/api/app/login', body={'username': 'li', 'password': '123123'})
j = jload(txt) or {}
token = j.get('token') or (j.get('data') or {}).get('token')
check('T0', 'li/123123 登录成功且返回 token', st == 200 and bool(token), 'status=%s token=%s' % (st, (token or '')[:12]))

# ---------- 分组验证 ----------
print('\n[1] 商品池分组（核心修复点）')
st, txt = api('/merchant/api/app/products', token=token)
j = jload(txt) or {}
d = j.get('data') or j
frames = d.get('frames') or []
lenses = d.get('lenses') or []
fids = {x.get('id') for x in frames}
lids = {x.get('id') for x in lenses}
print('  frames ids =', sorted(fids))
print('  lenses ids =', sorted(lids))
check('T1', '接口 200 且返回分组结构', st == 200 and isinstance(frames, list) and isinstance(lenses, list),
      'status=%s frames=%d lenses=%d' % (st, len(frames), len(lenses)))
check('T1', 'id=1 黑金系列复古圆框眼镜 归 frames', 1 in fids, 'frames=%s' % sorted(fids))
check('T1', 'id=9 近视成镜配镜套餐A 归 frames', 9 in fids, 'frames=%s' % sorted(fids))
check('T1', 'id=14 半框钛架眼镜 归 frames', 14 in fids, 'frames=%s' % sorted(fids))
check('T1', 'id=2 商务钛金方形眼镜(type=FRAME) 仍归 frames', 2 in fids, 'frames=%s' % sorted(fids))
check('T1', '镜片 3/6/12 仍在 lenses', all(x in lids for x in (3, 6, 12)), 'lenses=%s' % sorted(lids))
check('T1', '镜架与镜片无交集', not (fids & lids), 'overlap=%s' % sorted(fids & lids))

# keyword 搜索（T3 TC24 回归）
st2, txt2 = api('/merchant/api/app/products?keyword=LC-001', token=token)
j2 = jload(txt2) or {}
d2 = j2.get('data') or j2
f2 = d2.get('frames') or []
l2 = d2.get('lenses') or []
check('T1', 'TC24 回归：keyword=LC-001 命中且在 frames（修复前在 lenses）',
      st2 == 200 and any(x.get('id') == 1 for x in f2),
      'status=%s frames=%s lenses=%s' % (st2, [x.get('id') for x in f2], [x.get('id') for x in l2]))

# ---------- 手动开单落库验证 ----------
print('\n[2] 手动开单 item_type 落库（关键：修复前 id=1 会写成 LENS）')
payload = {
    'consumerName': '修复验证-临时',
    'consumerPhone': '13900000001',
    'items': [{'id': 1, 'name': '黑金系列复古圆框眼镜', 'price': 288, 'qty': 1,
               'discount': 100, 'notDiscountable': False, 'itemType': 'FRAME'}],
    'processingFee': 0,
    'discount': 100,
    'paymentMethod': 'UNPAID',
    'pickupMethod': 'STORE_PICKUP',
    'prescription': None,
}
st3, txt3 = api('/merchant/api/app/orders', token=token, body=payload)
j3 = jload(txt3) or {}
print('  resp: %s' % txt3[:300])
order_id = j3.get('orderId') or (j3.get('data') or {}).get('orderId')
order_no = j3.get('orderNo') or (j3.get('data') or {}).get('orderNo')
check('T2', '手动开单成功返回 orderId', st3 == 200 and bool(order_id), 'status=%s orderId=%s orderNo=%s' % (st3, order_id, order_no))

if order_id:
    # 这条手动开单路径（MerchantAppWriteController POST /app/orders）：
    # 主单落 lc_spectacle_order（id=orderId），明细 lc_order_item.order_id 挂的是**配镜单 id**，
    # 不是 lc_order.id（lc_order 双写只发生在 AI 开单路径），所以直接按 order_id=orderId 查。
    row_so = sql('SELECT id,order_no,actual_pay_amount FROM lc_spectacle_order WHERE id=%s' % int(order_id))
    print('  lc_spectacle_order@id=%s -> %r' % (order_id, row_so))
    check('T2', '配镜单已生成', bool(row_so), row_so[:200])

    # 本次新增的明细只能按自增 id 圈定（order_id 会命中历史孤儿明细）
    items = sql("SELECT id,order_id,item_type,frame_name,lens_name,quantity,price "
                "FROM lc_order_item WHERE id > %d ORDER BY id" % base['items_max'])
    print('  lc_order_item -> %r' % items)
    check('T2', '明细已生成（1 行）', bool(items) and len(items.splitlines()) == 1, items[:250])
    if items:
        # 列序：id | order_id | item_type | frame_name | lens_name | quantity | price
        cols = items.splitlines()[0].split('\t')
        check('T2', '★ item_type 实际落库值 = FRAME（修复生效）',
              len(cols) >= 3 and cols[2] == 'FRAME', 'cols=%s' % cols)
        check('T2', '★ 商品落在 frame 槽（frame_name 有值、lens_name 为空）',
              len(cols) >= 5 and cols[3] not in ('', 'NULL') and cols[4] in ('NULL', ''),
              'frame=%s lens=%s' % (cols[3] if len(cols) > 3 else '?', cols[4] if len(cols) > 4 else '?'))

# ---------- 清理 ----------
print('\n[3] 清理测试数据')
# ★ 明细按自增 id 精确删（order_id 区间会误删历史孤儿行，见 base['items_max'] 注释）
sql('DELETE FROM lc_order_item WHERE id > %d' % base['items_max'])
sql('DELETE FROM lc_order WHERE id > %d' % base['o_max'])
sql('DELETE FROM lc_spectacle_order WHERE id > %d' % base['so_max'])
sql('DELETE FROM lc_payment_record WHERE id > %d' % base['pay_max'])
now = {
    'so_max': int(sql('SELECT IFNULL(MAX(id),0) FROM lc_spectacle_order') or 0),
    'o_max': int(sql('SELECT IFNULL(MAX(id),0) FROM lc_order') or 0),
    'items': int(sql('SELECT COUNT(*) FROM lc_order_item') or 0),
    'items_max': int(sql('SELECT IFNULL(MAX(id),0) FROM lc_order_item') or 0),
    'pay': int(sql('SELECT COUNT(*) FROM lc_payment_record') or 0),
}
print('  清理后 %r' % now)
check('T3', '配镜单数复原', now['so_max'] == base['so_max'], 'so_max=%d(基线%d)' % (now['so_max'], base['so_max']))
check('T3', '前台单数复原', now['o_max'] == base['o_max'], 'o_max=%d(基线%d)' % (now['o_max'], base['o_max']))
check('T3', '明细数复原（%d）' % base['items'], now['items'] == base['items'], 'items=%d' % now['items'])
check('T3', '明细 MAX(id) 复原', now.get('items_max', base['items_max']) == base['items_max'],
      'items_max=%s(基线%d)' % (now.get('items_max'), base['items_max']))

# 与备份表逐列比对：只校验数量会漏「删错行 + 数量恰好相等」的情况
bak_cnt = sql('SELECT COUNT(*) FROM lc_order_item_bak_20261022')
if bak_cnt and bak_cnt.isdigit():
    diff = sql("SELECT COUNT(*) FROM lc_order_item l JOIN lc_order_item_bak_20261022 b ON l.id=b.id "
               "WHERE NOT (l.frame_id<=>b.frame_id AND l.frame_image<=>b.frame_image "
               "AND l.frame_name<=>b.frame_name AND l.item_type<=>b.item_type "
               "AND l.lens_id<=>b.lens_id AND l.lens_name<=>b.lens_name AND l.order_id<=>b.order_id "
               "AND l.price<=>b.price AND l.quantity<=>b.quantity AND l.subtotal<=>b.subtotal "
               "AND l.material<=>b.material)")
    missing = sql("SELECT GROUP_CONCAT(b.id) FROM lc_order_item_bak_20261022 b "
                  "LEFT JOIN lc_order_item l ON l.id=b.id WHERE l.id IS NULL")
    check('T3', '与备份表逐列零差异（%s 行）' % bak_cnt,
          diff == '0' and (missing in ('', 'NULL')), 'diff_rows=%s missing_ids=%s' % (diff, missing))

# ---------- 汇总 ----------
print('\n' + '=' * 78)
total = len(results)
passed = sum(1 for r in results if r['ok'])
print('结果: %d/%d 通过' % (passed, total))
fails = [r for r in results if not r['ok']]
if fails:
    print('失败项:')
    for r in fails:
        print('  - [%s] %s | %s' % (r['group'], r['name'], r['detail']))
with open('/root/_app_fix_verify.json', 'w', encoding='utf-8') as f:
    json.dump({'results': results, 'passed': passed, 'total': total}, f, ensure_ascii=False, indent=1)
print('结果已写 /root/_app_fix_verify.json')
sys.exit(0 if passed == total else 1)
