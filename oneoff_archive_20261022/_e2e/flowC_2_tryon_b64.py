# -*- coding: utf-8 -*-
"""下载人像→base64→真实试戴"""
import sys, json, base64, urllib.request
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e')
from api_client import call

# 下载人像
req = urllib.request.Request("https://aka.doubaocdn.com/s/NiTfJp6qmt", headers={"User-Agent": "Mozilla/5.0"})
img = urllib.request.urlopen(req, timeout=60).read()
b64 = base64.b64encode(img).decode()
photo = "data:image/jpeg;base64," + b64
print("photo len:", len(photo))

body = {
    "deviceSn": "TC-MINIAPP",
    "frameId": 1,
    "frameName": "黑金系列复古圆框眼镜",
    "userPhoto": photo,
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
with open(r'D:\workspace-java\lenscabin-platform\_e2e\flowC_result2.json', 'w', encoding='utf-8') as f:
    json.dump(out, f, ensure_ascii=False, indent=2)
print("DONE")
