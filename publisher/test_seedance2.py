# -*- coding: utf-8 -*-
"""测试 Seedance 2.0 提交 + 音频"""
import json
import time
import urllib.request

API = "https://ark.cn-beijing.volces.com/api/v3/contents/generations/tasks"
KEY = "ark-ec7a427b-0f33-44a9-ac13-610e114b6cfc-f97f6"
MODEL = "doubao-seedance-2-0-260128"

body = {
    "model": MODEL,
    "content": [{"type": "text", "text": "一位戴眼镜的店员在眼镜店门口微笑，背景有舒缓的轻音乐，画面有环境音效"}],
    "duration": 5,
    "ratio": "9:16",
    "generate_audio": True,
    "watermark": False,
}
req = urllib.request.Request(API, data=json.dumps(body).encode('utf-8'),
                             headers={'Content-Type': 'application/json', 'Authorization': 'Bearer ' + KEY},
                             method='POST')
with urllib.request.urlopen(req, timeout=60) as resp:
    data = json.loads(resp.read().decode('utf-8'))
    tid = data.get('id')
    print('TASK_ID:', tid)
    print('RESP:', json.dumps(data, ensure_ascii=False)[:400])

# 轮询
for i in range(40):
    time.sleep(10)
    req2 = urllib.request.Request(API + "/" + tid, headers={'Authorization': 'Bearer ' + KEY})
    with urllib.request.urlopen(req2, timeout=30) as resp2:
        d2 = json.loads(resp2.read().decode('utf-8'))
    st = d2.get('status')
    print('poll', i, st)
    if st in ('succeeded', 'success', 'completed'):
        print('DONE:', json.dumps(d2, ensure_ascii=False)[:800])
        break
    if st in ('failed', 'error'):
        print('FAIL:', json.dumps(d2, ensure_ascii=False)[:500])
        break
