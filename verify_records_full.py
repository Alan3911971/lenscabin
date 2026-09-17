# -*- coding: utf-8 -*-
import json, urllib.request

def get(url):
    req = urllib.request.Request(url)
    try:
        resp = urllib.request.urlopen(req, timeout=30)
        return resp.status, resp.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()

print('=== records 最新（应含 recordId=71）===')
code, res = get('https://lenscabin.com/api/v1/device/records?deviceSn=TC-MINIAPP&limit=3')
print('HTTP', code)
j = json.loads(res)
print('success:', j.get('success'))
for r in j.get('records', []):
    print(' - id=%s frame=%s img=%s time=%s' % (r['id'], r.get('frameName'), r.get('resultImage'), r.get('createTime')))

print()
print('=== 验证图片公网可访问 ===')
for r in j.get('records', [])[:1]:
    img = 'https://lenscabin.com' + r.get('resultImage', '')
    code, _ = get(img)
    print(img, '->', code)
