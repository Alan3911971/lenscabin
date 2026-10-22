# -*- coding: utf-8 -*-
"""流程C：真实AI试戴调用(带重试输出)"""
import sys, json, time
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
out = {}
try:
    st, d = call('POST', '/api/v1/device/tryon', body=body, timeout=240)
    out["status"] = st
    out["resp"] = d
except Exception as e:
    out["error"] = str(e)
with open(r'D:\workspace-java\lenscabin-platform\_e2e\flowC_result.json', 'w', encoding='utf-8') as f:
    json.dump(out, f, ensure_ascii=False, indent=2)
print("DONE")
