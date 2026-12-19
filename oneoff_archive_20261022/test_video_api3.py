# 密钥已移除（2026-11-10），执行前请用环境变量注入，勿再写字面量
import json
import urllib.request
import urllib.error
import time

api_url = "https://ark.cn-beijing.volces.com/api/v3/contents/generations/tasks"
api_key = "__REDACTED_da3e4e08__"

# 先测 model 名变体
models = [
    "doubao-seedance-1-0-pro-250528",
    "doubao-seedance-1-0-pro"
]

for model in models:
    payload = {
        "model": model,
        "content": [{"type": "text", "text": "一只戴着黑色眼镜框的卡通猫，坐在办公桌前看电脑，眼睛疲劳揉眼，然后戴上防蓝光眼镜后精神焕发，画面温馨明亮，产品种草风格"}],
        "generate_audio": True,
        "ratio": "9:16",
        "duration": 5,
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
        print("FULL:", json.dumps(body, ensure_ascii=False)[:400])
        task_id = body.get('id', '')
        if task_id:
            time.sleep(3)
            qreq = urllib.request.Request(api_url + "/" + task_id, headers={
                'Authorization': 'Bearer ' + api_key
            })
            qresp = urllib.request.urlopen(qreq, timeout=30)
            qbody = json.loads(qresp.read().decode('utf-8'))
            print("QUERY:", json.dumps(qbody, ensure_ascii=False)[:500])
        break
    except urllib.error.HTTPError as e:
        err = e.read().decode('utf-8')[:300]
        print(f"{model}: HTTP {e.code} -> {err}")
    except Exception as e:
        print(f"{model}: ERROR -> {e}")
