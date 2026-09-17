# -*- coding: utf-8 -*-
import json, io, urllib.request, time

payload = json.load(io.open('tryon_test_payload.json', encoding='utf-8'))

def post(url, body):
    req = urllib.request.Request(url, data=json.dumps(body).encode(),
                                 headers={'Content-Type': 'application/json'})
    try:
        resp = urllib.request.urlopen(req, timeout=120)
        return resp.status, resp.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()
    except Exception as e:
        return -1, str(e)[:200]

print('=== 1) analyze 脸型分析 ===')
code, body = post('https://lenscabin.com/api/v1/device/analyze', payload)
print('HTTP', code)
try:
    j = json.loads(body)
    print('success:', j.get('success'), '| faceShape:', j.get('faceShape'), '| advice:', str(j.get('faceAdvice'))[:80])
except Exception:
    print(body[:300])

print()
print('=== 2) tryon 试戴生成（5.0 lite）===')
code, body = post('https://lenscabin.com/api/v1/device/tryon', payload)
print('HTTP', code)
try:
    j = json.loads(body)
    print('success:', j.get('success'), '| recordId:', j.get('recordId'),
          '| resultImage:', str(j.get('resultImage'))[:80], '| quotaRemaining:', j.get('quotaRemaining'))
except Exception:
    print(body[:300])
