# -*- coding: utf-8 -*-
"""流程A-1：网站登录态探测（地址/订单/试戴记录）"""
import sys, time, json
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e')
from api_client import call

TOKEN = "site_32_%d" % int(time.time()*1000)

print("== 1. 用户信息 ==")
st, me = call('GET', '/api/v1/auth/me', token=TOKEN)
print(st, json.dumps(me, ensure_ascii=False)[:300])

print("== 2. 地址列表 ==")
st, addr = call('GET', '/api/v1/addresses?userId=32', token=TOKEN)
print(st, json.dumps(addr, ensure_ascii=False)[:500])

print("== 3. 订单列表 ==")
st, od = call('GET', '/api/v1/orders/list?page=1&limit=5', token=TOKEN)
print(st, json.dumps(od, ensure_ascii=False)[:600])

print("== 4. 试戴记录 ==")
st, tr = call('GET', '/api/v1/tryon/studio/records?customerId=32&page=0&size=5', token=TOKEN)
print(st, json.dumps(tr, ensure_ascii=False)[:600])

print("== 5. 购物车 ==")
st, cart = call('GET', '/api/v1/cart?userId=32', token=TOKEN)
print(st, json.dumps(cart, ensure_ascii=False)[:400])
