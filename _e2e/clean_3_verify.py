# -*- coding: utf-8 -*-
"""清理后验证2: 正确路由"""
import sys, io, json
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e')
import api_client
out = io.StringIO()

r = api_client.call('GET', '/api/v1/orders/list?userId=32&page=1&limit=50')
out.write("C端用户32订单: " + json.dumps(r, ensure_ascii=False)[:600] + "\n")

# 试戴记录路由查找
r = api_client.call('GET', '/api/v1/tryon/media/records?userId=32')
out.write("试戴media记录: " + json.dumps(r, ensure_ascii=False)[:300] + "\n")

# 售后列表
r = api_client.call('GET', '/api/v1/aftersale/list?userId=32')
out.write("售后list: " + json.dumps(r, ensure_ascii=False)[:300] + "\n")

with open(r'D:\workspace-java\lenscabin-platform\_e2e\clean_verify.txt', 'w', encoding='utf-8') as f:
    f.write(out.getvalue())
print("DONE")
