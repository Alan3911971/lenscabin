# -*- coding: utf-8 -*-
"""流程A-2：网页端下单（真实流程，金额0.01元）+ 微信支付下单"""
import sys, time, json
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e')
from api_client import call

TOKEN = "site_32_%d" % int(time.time()*1000)

# 1. 网页端下单（SiteOrderController: POST /api/v1/public/orders）
order_body = {
    "phone": "13851918986",
    "addr": "丹阳御龙湾",
    "recipient": "Alan",
    "total": "0.01",
    "fulfillmentType": "delivery",
    "paymentMethod": "WECHAT",
    "items": [{
        "id": 1,
        "name": "黑金系列复古圆框眼镜",
        "image": "/uploads/round_229.jpg",
        "material": "TR90",
        "qty": 1,
        "price": 1
    }]
}
st, order = call('POST', '/api/v1/public/orders', order_body)
print("== 网页下单 ==")
print(st, json.dumps(order, ensure_ascii=False)[:500])
oid = order.get('data', {}).get('id')
order_no = order.get('data', {}).get('order_no')
print("orderId(前端):", oid, "| orderNo:", order_no)

# 2. 微信V2 NATIVE 支付下单
pay_body = {"order_no": order_no, "total": 1}
st, pay = call('POST', '/api/v1/public/pay/wechat', pay_body)
print("== 微信支付下单 ==")
print(st, json.dumps(pay, ensure_ascii=False)[:500])
code_url = pay.get('data', {}).get('code_url')
print("code_url:", (code_url or '')[:80])
