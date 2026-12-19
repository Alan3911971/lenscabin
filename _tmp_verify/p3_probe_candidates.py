import json
import subprocess
import time
import urllib.error
import urllib.request

cfg = subprocess.run(
    ['mysql', '--defaults-file=/root/.my.cnf', '-N', '-B', 'lenscabin_com', '-e',
     "select config_value from lc_saas_config where config_key='geo.provider.list'"],
    capture_output=True, text=True).stdout.strip()

data = json.loads(cfg)
zy = data[0]
base = zy['baseUrl'].rstrip('/') + '/images/generations'
models = {m['code']: m.get('apiKey') or '' for m in zy['models']}
ctrl_key = models.get('Doubao-seedream-4.5') or ''
print('BASE=%s' % base)
print('CTRL_KEY_LEN=%d' % len(ctrl_key))
print('KNOWN_MODELS=%s' % ','.join(models.keys()))
print('---')

# I1..I9：平台目录展示名，真实 code 未知，按展示名原样试探
CANDS = [
    'Wan2.6-Image',
    'Doubao-seedream-4.0',
    'Doubao-seedream-4.5',          # 对照：现状在用
    'Doubao-seedream-5.0-lite',
    'doubao-seedream-5.0-pro-0724',
    'qwen-image-edit-plus',
    'qwen-image-edit',
    'qwen-image-2.0-pro',
    'qwen-image-edit-max',
]

for c in CANDS:
    body = {
        "model": c,
        "prompt": "a red apple on a white table, product photo",
        "size": "1024x1024",
        "response_format": "url",
    }
    req = urllib.request.Request(
        base, data=json.dumps(body).encode(),
        headers={'Content-Type': 'application/json', 'Authorization': 'Bearer ' + ctrl_key})
    t0 = time.time()
    try:
        r = urllib.request.urlopen(req, timeout=150)
        txt = r.read().decode()
        print('%-32s HTTP %d  %.1fs  %s' % (c, r.status, time.time() - t0, txt[:150].replace('\n', ' ')))
    except urllib.error.HTTPError as e:
        print('%-32s HTTP %d  %.1fs  %s' % (c, e.code, time.time() - t0, e.read().decode()[:150].replace('\n', ' ')))
    except Exception as e:
        print('%-32s EXC %s  %.1fs  %s' % (c, type(e).__name__, time.time() - t0, str(e)[:100]))
