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
seedream_key = models.get('Doubao-seedream-4.5', '')
qwen_key = models.get('qwen3.7-flash', '')

print('=== 定性 401：区分「模型不存在」与「key 未授权该模型」===')
cases = [
    ('完全不存在的模型码 + seedream key', 'no-such-model-xyz-0000', seedream_key),
    ('qwen 文本模型跑图像端点 + 自己的 key', 'qwen3.7-flash', qwen_key),
    ('qwen 文本模型跑图像端点 + seedream key', 'qwen3.7-flash', seedream_key),
    ('seedream-4.5 + 空 key', 'Doubao-seedream-4.5', ''),
    ('seedream-4.5 + 正确 key + 合法尺寸', 'Doubao-seedream-4.5', seedream_key),
]
for label, model, key in cases:
    body = {"model": model, "prompt": "a red apple on a white table",
            "size": "2048x2048", "response_format": "url"}
    req = urllib.request.Request(
        base, data=json.dumps(body).encode(),
        headers={'Content-Type': 'application/json', 'Authorization': 'Bearer ' + key})
    t0 = time.time()
    try:
        r = urllib.request.urlopen(req, timeout=180)
        txt = r.read().decode()
        print('%-42s HTTP %d %.1fs %s' % (label, r.status, time.time() - t0, txt[:120].replace('\n', ' ')))
    except urllib.error.HTTPError as e:
        print('%-42s HTTP %d %.1fs %s' % (label, e.code, time.time() - t0, e.read().decode()[:120].replace('\n', ' ')))
    except Exception as e:
        print('%-42s EXC %s %s' % (label, type(e).__name__, str(e)[:80]))

print()
print('=== 火山备块凭证是否就绪（只查长度，不打印值）===')
r = subprocess.run(['mysql', '--defaults-file=/root/.my.cnf', '-N', '-B', 'lenscabin_com', '-e',
                    "select config_key, char_length(config_value) from lc_saas_config "
                    "where config_key like 'huoshan.%';"], capture_output=True, text=True)
print(r.stdout.strip() or '(huoshan.* 无行)')
