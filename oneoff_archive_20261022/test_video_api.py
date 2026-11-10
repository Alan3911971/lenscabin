# 密钥已移除（2026-11-10），执行前请用环境变量注入，勿再写字面量
import json
import urllib.request
import urllib.error
import time

api_url = "https://ark.cn-beijing.volces.com/api/v3/videos/generations"
api_key = "__REDACTED_da3e4e08__"

# 测试模型列表
models = [
    "doubao-seedance-1-0-lite",
    "doubao-seedance-1-0-lite-250528",
    "doubao-seedance-1-0-pro-250528",
    "seedance-1-0-lite",
    "doubao-seedance-1-0-pro"
]

for model in models:
    payload = {
        "model": model,
        "content": [{"type": "text", "text": "一只戴眼镜的卡通猫，快速眨眼，浅色背景，产品展示风格"}],
        "duration": "5s",
        "resolution": "720p"
    }
    req = urllib.request.Request(api_url, data=json.dumps(payload).encode('utf-8'), headers={
        'Content-Type': 'application/json',
        'Authorization': 'Bearer ' + api_key
    })
    try:
        resp = urllib.request.urlopen(req, timeout=30)
        body = json.loads(resp.read().decode('utf-8'))
        task_id = body.get('id', '')
        print(f"{model}: SUBMIT OK, taskId={task_id}")
        # 提交成功后测试查询
        time.sleep(2)
        qreq = urllib.request.Request(api_url + "/" + task_id, headers={
            'Authorization': 'Bearer ' + api_key
        })
        qresp = urllib.request.urlopen(qreq, timeout=30)
        qbody = json.loads(qresp.read().decode('utf-8'))
        print(f"  query status: {qbody.get('status')}")
        break
    except urllib.error.HTTPError as e:
        err = e.read().decode('utf-8')[:200]
        print(f"{model}: HTTP {e.code} -> {err}")
    except Exception as e:
        print(f"{model}: ERROR -> {e}")
