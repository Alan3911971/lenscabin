import base64
import json
import subprocess
import time
import urllib.error
import urllib.request

q = subprocess.run(
    ['mysql', '--defaults-file=/root/.my.cnf', '-N', '-B', 'lenscabin_com', '-e',
     "select config_key, config_value from lc_saas_config where config_key in "
     "('huoshan.ark_api_key','huoshan.ark_model');"],
    capture_output=True, text=True).stdout.strip().splitlines()
cfg = {}
for line in q:
    k, v = line.split('\t', 1)
    cfg[k] = v

ark_key = cfg.get('huoshan.ark_api_key', '')
ark_model = cfg.get('huoshan.ark_model', '')
print('ARK_MODEL=%s  KEY_LEN=%d' % (ark_model, len(ark_key)))

FACE = '/opt/lenscabin/uploads/tryon/20261104/707f7ebda42a4d27b0c8b9a881adb91f.jpg'
FRAME = '/opt/lenscabin/uploads/half_mykita.jpg'

face_b64 = 'data:image/jpeg;base64,' + base64.b64encode(open(FACE, 'rb').read()).decode()
try:
    frame_b64 = 'data:image/png;base64,' + base64.b64encode(open(FRAME, 'rb').read()).decode()
    print('FRAME_OK bytes=%d' % len(open(FRAME, 'rb').read()))
except Exception as e:
    frame_b64 = None
    print('FRAME_MISSING', e)

prompt = ("图1是人物自拍，图2是眼镜产品图。将图2中的眼镜精确佩戴到图1人物脸上，"
          "镜框对齐眼眶，保持人物五官与背景不变，原生照片质感。")

body = {
    "model": ark_model,
    "prompt": prompt,
    "image": [face_b64, frame_b64] if frame_b64 else [face_b64],
    "size": "2048x2048",
    "response_format": "url",
    "watermark": False,
}
payload = json.dumps(body).encode()
print('REQ_BYTES=%d  images=%d' % (len(payload), len(body['image'])))

req = urllib.request.Request(
    'https://ark.cn-beijing.volces.com/api/v3/images/generations',
    data=payload,
    headers={'Content-Type': 'application/json', 'Authorization': 'Bearer ' + ark_key})
t0 = time.time()
try:
    r = urllib.request.urlopen(req, timeout=180)
    txt = r.read().decode()
    print('ARK_HTTP %d  %.1fs' % (r.status, time.time() - t0))
    j = json.loads(txt)
    d = (j.get('data') or [{}])[0]
    u = d.get('url') or ''
    print('HAS_URL=%s  ID=%s' % (bool(u), j.get('id', '')))
    print('URL_PREFIX=%s' % u[:80])
    print('USAGE=%s' % json.dumps(j.get('usage')) if j.get('usage') else 'USAGE=None')
except urllib.error.HTTPError as e:
    print('ARK_HTTP %d  %.1fs  %s' % (e.code, time.time() - t0, e.read().decode()[:300]))
except Exception as e:
    print('ARK_EXC %s %.1fs %s' % (type(e).__name__, time.time() - t0, str(e)[:200]))
