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
ark_key = cfg['huoshan.ark_api_key']
ark_model = cfg['huoshan.ark_model']

FACE = '/opt/lenscabin/uploads/tryon/20261104/707f7ebda42a4d27b0c8b9a881adb91f.jpg'
FRAME_URL = 'https://lenscabin.com/uploads/half_mykita.jpg'

face_b64 = 'data:image/jpeg;base64,' + base64.b64encode(open(FACE, 'rb').read()).decode()
frame_raw = urllib.request.urlopen(FRAME_URL, timeout=30).read()
print('FRAME_FETCH bytes=%d' % len(frame_raw))
frame_b64 = 'data:image/jpeg;base64,' + base64.b64encode(frame_raw).decode()

prompt = ("图1是人物自拍，图2是眼镜产品图。将图2中的眼镜精确佩戴到图1人物脸上，"
          "镜框对齐眼眶，保持人物五官与背景不变，原生照片质感。")
body = {
    "model": ark_model,
    "prompt": prompt,
    "image": [face_b64, frame_b64],
    "size": "2048x2048",
    "response_format": "url",
    "watermark": False,
}
payload = json.dumps(body).encode()
print('REQ_BYTES=%d images=%d model=%s' % (len(payload), len(body['image']), ark_model))

req = urllib.request.Request(
    'https://ark.cn-beijing.volces.com/api/v3/images/generations',
    data=payload,
    headers={'Content-Type': 'application/json', 'Authorization': 'Bearer ' + ark_key})
t0 = time.time()
try:
    r = urllib.request.urlopen(req, timeout=240)
    j = json.loads(r.read().decode())
    u = (j.get('data') or [{}])[0].get('url') or ''
    print('ARK_DUAL_HTTP %d  %.1fs  HAS_URL=%s  USAGE=%s' % (
        r.status, time.time() - t0, bool(u), json.dumps(j.get('usage'))))
except urllib.error.HTTPError as e:
    print('ARK_DUAL_HTTP %d  %.1fs  %s' % (e.code, time.time() - t0, e.read().decode()[:300]))
except Exception as e:
    print('ARK_DUAL_EXC %s %.1fs %s' % (type(e).__name__, time.time() - t0, str(e)[:200]))
