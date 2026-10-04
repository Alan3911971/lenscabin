# -*- coding: utf-8 -*-
"""流程C：真实AI试戴调用"""
import sys, json
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e')
from api_client import call

body = {
    "deviceSn": "TC-MINIAPP",
    "frameId": 1,
    "frameName": "黑金系列复古圆框眼镜",
    "userPhoto": "https://aka.doubaocdn.com/s/NiTfJp6qmt",
    "customerId": 32,
    "faceData": "test-e2e-flowC"
}
st, d = call('POST', '/api/v1/device/tryon', body=body, timeout=180)
print("STATUS:", st)
print(json.dumps(d, ensure_ascii=False)[:800])
