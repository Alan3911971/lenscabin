# -*- coding: utf-8 -*-
"""测试 OmniRoute 网关是否恢复"""
import json
import urllib.request

URL = "http://lingdie.com:20128/v1/chat/completions"
KEY = "sk-d57065a6f41ca163-3c5bc7-a476a3b5"
MODEL = "high-availability"

body = {
    "model": MODEL,
    "messages": [
        {"role": "system", "content": "你是一个营销内容助手，回答简短。"},
        {"role": "user", "content": "用一句话介绍眼镜工厂直销的优势"}
    ],
    "max_tokens": 200,
    "temperature": 0.7
}
req = urllib.request.Request(URL, data=json.dumps(body).encode('utf-8'),
                             headers={'Content-Type': 'application/json', 'Authorization': 'Bearer ' + KEY},
                             method='POST')
try:
    with urllib.request.urlopen(req, timeout=90) as resp:
        data = json.loads(resp.read().decode('utf-8'))
        print("OK")
        print("MODEL:", data.get('model'))
        try:
            print("CONTENT:", data['choices'][0]['message']['content'][:200])
        except Exception:
            print("RESP:", json.dumps(data, ensure_ascii=False)[:400])
except urllib.error.HTTPError as e:
    print("HTTP", e.code, e.read().decode('utf-8', 'ignore')[:400])
except Exception as e:
    print("ERR", str(e)[:300])
