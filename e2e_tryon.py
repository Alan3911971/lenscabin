# -*- coding: utf-8 -*-
import json, io, urllib.request

body = json.load(io.open('tryon_body_real.json', encoding='utf-8'))
photo = body['photoBase64']
payload = {
    'deviceSn': 'TC-MINIAPP',
    'userPhoto': photo,
    'frameId': 15,
    'frameName': '测试方形镜框'
}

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

print('=== tryon 试戴生成（5.0 lite，字段名修正）===')
code, res = post('https://lenscabin.com/api/v1/device/tryon', payload)
print('HTTP', code)
try:
    j = json.loads(res)
    print('success:', j.get('success'), '| message:', str(j.get('message'))[:80],
          '| recordId:', j.get('recordId'),
          '| resultImage:', str(j.get('resultImage'))[:80],
          '| quotaRemaining:', j.get('quotaRemaining'))
except Exception:
    print(res[:400])
