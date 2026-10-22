# -*- coding: utf-8 -*-
"""验证C端会员试戴记录接口"""
import sys, json, urllib.request
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e')
from api_client import call

# 1. C端试戴记录
for path in ['/api/v1/tryon/records?customerId=32', '/api/v1/tryon-records?customerId=32',
             '/api/v1/customers/32/tryon-records']:
    try:
        st, d = call('GET', path, timeout=30)
        print(path, st, json.dumps(d, ensure_ascii=False)[:300])
    except Exception as e:
        print(path, "ERR", str(e)[:150])

# 2. 结果图可访问性
try:
    r = urllib.request.urlopen("https://lenscabin.com/uploads/tryon/20261003/b8b9001e0e5341f88cbfe673a2041d1c.jpg", timeout=30)
    print("IMG_STATUS", r.status, r.headers.get('Content-Type'), r.headers.get('Content-Length'))
except Exception as e:
    print("IMG_ERR", str(e)[:200])
