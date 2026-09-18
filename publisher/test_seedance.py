# -*- coding: utf-8 -*-
"""测试方舟不同 Seedance 模型是否可用 + 是否支持音频"""
import json
import sys
import urllib.request

API = "https://ark.cn-beijing.volces.com/api/v3/contents/generations/tasks"
KEY = "ark-ec7a427b-0f33-44a9-ac13-610e114b6cfc-f97f6"
MODELS = ["doubao-seedance-2-0-250528", "doubao-seedance-2-5-250901", "doubao-seedance-1-5-pro-250528"]

def test(model):
    body = {
        "model": model,
        "content": [{"type": "text", "text": "一个人戴着眼镜微笑，环境有轻音乐"}],
        "duration": 5,
        "ratio": "9:16",
        "generate_audio": True,
        "watermark": False,
    }
    req = urllib.request.Request(API, data=json.dumps(body).encode('utf-8'),
                                 headers={'Content-Type': 'application/json', 'Authorization': 'Bearer ' + KEY},
                                 method='POST')
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            data = json.loads(resp.read().decode('utf-8'))
            print(model, '-> OK taskId=', data.get('id', 'none'))
            return True
    except urllib.error.HTTPError as e:
        err = e.read().decode('utf-8', 'ignore')[:300]
        print(model, '-> HTTP', e.code, err)
        return False
    except Exception as e:
        print(model, '-> ERR', str(e)[:200])
        return False

for m in MODELS:
    test(m)
