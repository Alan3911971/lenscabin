import json
import urllib.request
import urllib.error

api_url = "https://ark.cn-beijing.volces.com/api/v3/contents/generations/tasks"
api_key = "ark-ec7a427b-0f33-44a9-ac13-610e114b6cfc-f97f6"

models = [
    "doubao-seedance-1-0-lite-250528",
    "doubao-seedance-1-0-pro-250528",
    "doubao-seedance-2-5-260628",
    "doubao-seedance-2-0-250915",
    "doubao-seedance-1-0-lite",
    "doubao-seedance-2-0-fast-250915"
]

for model in models:
    payload = {
        "model": model,
        "content": [{"type": "text", "text": "一只戴着眼镜的卡通猫眨眼，浅色背景"}],
        "duration": 5,
        "ratio": "9:16",
        "watermark": False
    }
    req = urllib.request.Request(api_url, data=json.dumps(payload).encode('utf-8'), headers={
        'Content-Type': 'application/json',
        'Authorization': 'Bearer ' + api_key
    })
    try:
        resp = urllib.request.urlopen(req, timeout=30)
        body = json.loads(resp.read().decode('utf-8'))
        print(f"{model}: SUBMIT OK, taskId={body.get('id', '')}")
        break
    except urllib.error.HTTPError as e:
        err = e.read().decode('utf-8')[:150]
        print(f"{model}: HTTP {e.code} -> {err}")
    except Exception as e:
        print(f"{model}: ERROR -> {e}")
