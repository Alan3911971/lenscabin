# 密钥已移除（2026-11-10），执行前请用环境变量注入，勿再写字面量
import json
import urllib.request
import urllib.error
import time

url = "http://lingdie.com:20128/v1/chat/completions"
api_key = "__REDACTED_f5fc6470__"

# 模拟Java请求格式：带system prompt + 长中文输入 + 2000 tokens
payload = {
    "model": "high-availability",
    "messages": [
        {"role": "system", "content": "你是眼镜行业的营销专家，擅长内容创作。"},
        {"role": "user", "content": "请为以下产品需求生成5个内容选题，编号为选题1-5。每个选题必须包含：选题标题、内容方向、内容框架、适合平台、传播亮点。5个选题要有明显差异化，覆盖不同内容类型（如场景种草、知识科普、情感共鸣、测评对比、时尚搭配等）。直接输出5个完整选题，不要提问。\n\n产品需求：新款磁吸墨镜夹片，一秒变墨镜，适合开车通勤人群，主打便携时尚，价格99-199元"}
    ],
    "max_tokens": 2000
}

req = urllib.request.Request(url, data=json.dumps(payload).encode('utf-8'), headers={
    'Content-Type': 'application/json',
    'Authorization': 'Bearer ' + api_key
})

print("模拟Java请求格式测试...")
try:
    resp = urllib.request.urlopen(req, timeout=90)
    body = json.loads(resp.read().decode('utf-8'))
    content = body.get('choices', [{}])[0].get('message', {}).get('content', '')
    print("SUCCESS, 内容长度:", len(content))
    print("开头:", content[:100])
except urllib.error.HTTPError as e:
    print("HTTP ERROR:", e.code)
    print(e.read().decode('utf-8')[:300])
except Exception as e:
    print("ERROR:", e)
