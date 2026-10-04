# -*- coding: utf-8 -*-
"""流程D：顾客填写退货物流"""
import sys, json
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e')
from api_client import call

st, d = call('POST', '/api/v1/aftersale/return-ship/17', body={
    "returnExpressCompany": "顺丰速运",
    "returnExpressNo": "SF-TEST-20261003"
}, timeout=60)
print(st, json.dumps(d, ensure_ascii=False)[:500])
