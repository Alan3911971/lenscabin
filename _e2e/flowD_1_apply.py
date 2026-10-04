# -*- coding: utf-8 -*-
"""流程D：真实退款申请"""
import sys, json
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e')
from api_client import call

body = {
    "type": "refund",
    "storeId": 1,
    "orderId": 103,
    "refundType": "RETURN",
    "reason": "镜框不合适，申请退款（E2E联调测试）",
    "refundAmount": "0.01",
    "customerName": "alan",
    "customerPhone": "13851918986"
}
st, d = call('POST', '/api/v1/aftersale/create', body=body, timeout=60)
print(st, json.dumps(d, ensure_ascii=False, indent=1)[:1000])
