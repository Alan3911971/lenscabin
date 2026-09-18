# -*- coding: utf-8 -*-
"""列出方舟账号全部可用模型（含 seedance 相关）"""
import json
import urllib.request

KEY = "ark-ec7a427b-0f33-44a9-ac13-610e114b6cfc-f97f6"
url = "https://ark.cn-beijing.volces.com/api/v3/models"
req = urllib.request.Request(url, headers={'Authorization': 'Bearer ' + KEY})
with urllib.request.urlopen(req, timeout=20) as resp:
    data = json.loads(resp.read().decode('utf-8'))
models = data.get('data', [])
print('total:', len(models))
for m in models:
    mid = m.get('id', '')
    name = m.get('name', '')
    status = m.get('status', '')
    if 'seedance' in mid.lower() or 'seedance' in name.lower() or 'video' in mid.lower() or 'video' in name.lower():
        print(mid, '|', name, '|', status)
