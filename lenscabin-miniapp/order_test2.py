# -*- coding: utf-8 -*-
"""LC-TEST-001 第二轮：修正验证（详情用spectacleOrder.id、售后查refunds）"""
import json, io, urllib.request

BASE = 'https://lenscabin.com/api/v1'
OUT = []

def req(method, path, body=None):
    url = BASE + path
    data = json.dumps(body).encode('utf-8') if body is not None else None
    r = urllib.request.Request(url, data=data, method=method, headers={'Content-Type': 'application/json'})
    try:
        with urllib.request.urlopen(r, timeout=20) as resp:
            return json.loads(resp.read().decode('utf-8'))
    except urllib.error.HTTPError as e:
        return {'http_error': e.code, 'body': e.read().decode('utf-8', 'ignore')}
    except Exception as e:
        return {'exception': str(e)}

def log(tag, obj):
    OUT.append('%s => %s' % (tag, json.dumps(obj, ensure_ascii=False)[:600]))

# 1) 订单列表（取 spectacleOrder.id）
lst = req('GET', '/orders/list?phone=13900001111&limit=10')
orders = lst.get('orders', [])
log('1.list', {'total': lst.get('total'), 'orders': [(x.get('id'), x.get('orderNo'), x.get('status'), x.get('deliveryMode')) for x in orders]})

# 2) 详情：用 list 返回的 id（spectacleOrder.id）查快递单
if orders:
    e = [o for o in orders if o.get('deliveryMode') == 'EXPRESS']
    if e:
        sid = e[0].get('id')
        det = req('GET', '/orders/detail?orderId=%s' % sid)
        d = det.get('order', {})
        log('2.detail-express', {'orderNo': d.get('orderNo'), 'status': d.get('status'),
            'processingStatus': d.get('processingStatus'), 'deliveryMode': d.get('deliveryMode'),
            'receiverName': d.get('receiverName'), 'receiverPhone': d.get('receiverPhone'),
            'items': [(i.get('productName'), i.get('image'), i.get('price'), i.get('quantity')) for i in det.get('items', [])]})
    p = [o for o in orders if o.get('deliveryMode') == 'PICKUP']
    if p:
        sid2 = p[0].get('id')
        det2 = req('GET', '/orders/detail?orderId=%s' % sid2)
        d2 = det2.get('order', {})
        log('2.detail-pickup', {'orderNo': d2.get('orderNo'), 'status': d2.get('status'),
            'deliveryMode': d2.get('deliveryMode'), 'items': len(det2.get('items', []))})

# 3) 售后列表（refunds 字段）
asl = req('GET', '/aftersale/list?phone=13900001111')
log('3.aftersale', {'count': asl.get('count'),
    'refunds': [{'id': x.get('id'), 'refundType': x.get('refundType'), 'status': x.get('status'),
                 'reason': x.get('reason'), 'amount': x.get('refundAmount'), 'orderId': x.get('orderId')} for x in asl.get('refunds', [])]})

# 4) 支付参数接口（无 openid 预期提示登录）
if orders:
    pay = req('POST', '/orders/%s/pay' % orders[0].get('id'), {'openid': ''})
    log('4.pay-noopenid', pay)

io.open(r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\order_test2.txt', 'w', encoding='utf-8').write('\n'.join(OUT))
print('done')
