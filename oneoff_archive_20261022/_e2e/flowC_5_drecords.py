# -*- coding: utf-8 -*-
"""C端设备试戴记录"""
import sys, json
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e')
from api_client import call

st, d = call('GET', '/api/v1/device/records?deviceSn=TC-MINIAPP&limit=3', timeout=30)
print(st, json.dumps(d, ensure_ascii=False)[:600])
