# -*- coding: utf-8 -*-
"""C端API订单状态 + 后台API订单状态"""
import sys, time, json
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e')
from api_client import call

TOKEN = "site_32_%d" % int(time.time()*1000)

st, od = call('GET', '/api/v1/orders/list?page=1&limit=3', token=TOKEN)
if od.get('orders'):
    o = od['orders'][0]
    print("C端最新订单:", json.dumps({k: o.get(k) for k in ('id','orderNo','status','totalAmount')}, ensure_ascii=False))
else:
    print("C端订单:", json.dumps(od, ensure_ascii=False)[:300])

st, mo = call('GET', '/api/v1/merchant/orders?page=1&size=5&keyword=LC17910403212771001')
print("后台订单查询 status:", st)
print(json.dumps(mo, ensure_ascii=False)[:900])
