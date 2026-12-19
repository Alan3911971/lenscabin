# -*- coding: utf-8 -*-
import json, io, urllib.request

body = json.load(io.open('tryon_body_real.json', encoding='utf-8'))
photo = body['photoBase64']

def post(url, payload):
    req = urllib.request.Request(url, data=json.dumps(payload).encode(),
                                 headers={'Content-Type': 'application/json'})
    try:
        resp = urllib.request.urlopen(req, timeout=180)
        return resp.status, resp.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()
    except Exception as e:
        return -1, str(e)[:200]

print('=== analyze（验证真实视觉模型，非降级）===')
code, res = post('https://lenscabin.com/api/v1/device/analyze', {'deviceSn': 'TC-MINIAPP', 'photoBase64': photo})
print('HTTP', code)
try:
    j = json.loads(res)
    print('success:', j.get('success'), '| faceShape:', j.get('faceShape'), '| 推荐数:', len(j.get('recommendations') or []))
except Exception:
    print(res[:300])
