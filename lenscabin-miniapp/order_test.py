# -*- coding: utf-8 -*-
"""LC-TEST-001 完整下单履约流程测试（生产 API）"""
import json, io, time, urllib.request

BASE = 'https://lenscabin.com/api/v1'
OUT = []

def req(method, path, body=None):
    url = BASE + path
    data = json.dumps(body).encode('utf-8') if body is not None else None
    r = urllib.request.Request(url, data=data, method=method,
        headers={'Content-Type': 'application/json'})
    try:
        with urllib.request.urlopen(r, timeout=20) as resp:
            return json.loads(resp.read().decode('utf-8'))
    except urllib.error.HTTPError as e:
        return {'http_error': e.code, 'body': e.read().decode('utf-8', 'ignore')}
    except Exception as e:
        return {'exception': str(e)}

def log(tag, obj):
    OUT.append('%s => %s' % (tag, json.dumps(obj, ensure_ascii=False)[:400]))

# 1) 注册专用测试用户（手机号唯一，LC-DU-001 校验）
uname = 'lc_order_test_%d' % int(time.time())
reg = req('POST', '/auth/register', {'username': uname, 'password': 'Test@123456', 'phone': '13900001111'})
log('1.register', reg)
uid = reg.get('userId')

# 2) 购物车/直接购买下单 - 快递配送（带 items 模拟前端下单）
o1 = req('POST', '/orders/create', {
    'userId': uid, 'deliveryType': 'express',
    'shippingName': '测试用户', 'shippingPhone': '13900001111',
    'shippingAddress': '江苏省苏州市测试路1号',
    'items': [{'productId': 4, 'quantity': 1, 'price': 358, 'name': '潮流猫眼眼镜'}]
})
log('2.order-express', o1)
oid1 = o1.get('orderId')

# 3) 直接下单 - 门店自取（不传地址，验证 PICKUP 免地址）
o2 = req('POST', '/orders/create', {
    'userId': uid, 'deliveryType': 'pickup',
    'shippingName': '测试用户', 'shippingPhone': '13900001111',
    'items': [{'productId': 4, 'quantity': 2, 'price': 358, 'name': '潮流猫眼眼镜'}]
})
log('3.order-pickup', o2)
oid2 = o2.get('orderId')

# 4) 订单列表（按手机号查，验证后台同步）
lst = req('GET', '/orders/list?phone=13900001111&limit=10')
log('4.order-list', {'total': lst.get('total'), 'orders': [(x.get('id'), x.get('orderNo'), x.get('status'), x.get('deliveryMode')) for x in lst.get('orders', [])]})

# 5) 订单详情（加工/物流字段）
if oid1:
    det = req('GET', '/orders/detail?orderId=%s' % oid1)
    d = det.get('order', {})
    log('5.detail', {'orderNo': d.get('orderNo'), 'status': d.get('status'),
                     'processingStatus': d.get('processingStatus'), 'deliveryMode': d.get('deliveryMode'),
                     'items': [(i.get('productName'), i.get('image'), i.get('price')) for i in det.get('items', [])]})

# 6) 退费两种模式（RETURN 退货退款 / EXCHANGE 换货）
if oid1:
    a1 = req('POST', '/aftersale/create', {
        'type': 'refund', 'customerName': '测试用户', 'customerPhone': '13900001111',
        'storeId': 1, 'orderId': oid1, 'reason': '测试-退货退款', 'refundType': 'RETURN', 'refundAmount': 358})
    log('6.aftersale-RETURN', a1)
    a2 = req('POST', '/aftersale/create', {
        'type': 'refund', 'customerName': '测试用户', 'customerPhone': '13900001111',
        'storeId': 1, 'orderId': oid1, 'reason': '测试-换货', 'refundType': 'EXCHANGE', 'refundAmount': 358})
    log('6.aftersale-EXCHANGE', a2)

# 7) 售后列表
asl = req('GET', '/aftersale/list?phone=13900001111')
log('7.aftersale-list', {'total': asl.get('total') if isinstance(asl, dict) else None,
                         'items': [{'id': x.get('id'), 'refundType': x.get('refundType'), 'status': x.get('status')} for x in asl.get('list', asl.get('items', []))] if isinstance(asl, dict) else []})

io.open(r'D:\workspace-java\lenscabin-platform\lenscabin-miniapp\order_test.txt', 'w', encoding='utf-8').write('\n'.join(OUT))
print('done, test user:', uname, 'uid:', uid)
