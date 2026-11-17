import base64, json, time, urllib.request, urllib.error

IMG = '/opt/lenscabin/uploads/tryon/20261104/707f7ebda42a4d27b0c8b9a881adb91f.jpg'
raw = open(IMG, 'rb').read()
b64 = base64.b64encode(raw).decode()
print('photo bytes=%d b64=%d' % (len(raw), len(b64)))

body = json.dumps({
    'deviceSn': 'TEST-GOV-NOREG-1104',
    'frameId': 14,
    'frameName': '半框钛架眼镜',
    'userPhoto': b64,
}).encode()

req = urllib.request.Request(
    'http://127.0.0.1:8081/api/v1/device/tryon',
    data=body, headers={'Content-Type': 'application/json'})
t0 = time.time()
try:
    r = urllib.request.urlopen(req, timeout=180)
    txt = r.read().decode()
    print('HTTP %d  elapsed %.1fs' % (r.status, time.time() - t0))
    print(txt[:700])
except urllib.error.HTTPError as e:
    print('HTTPError %d  elapsed %.1fs' % (e.code, time.time() - t0))
    print(e.read().decode()[:700])
except Exception as e:
    print('EXC %s: %s  elapsed %.1fs' % (type(e).__name__, e, time.time() - t0))
