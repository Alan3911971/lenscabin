# 密钥已移除（2026-11-10），执行前请用环境变量注入，勿再写字面量
import json
import urllib.request
import urllib.error

url = "http://lingdie.com:20128/v1/chat/completions"
api_key = "__REDACTED_f5fc6470__"

def test(max_tokens, system_prompt_len):
    payload = {
        "model": "high-availability",
        "messages": [
            {"role": "system", "content": "你是眼镜行业的营销专家。" * system_prompt_len},
            {"role": "user", "content": "请为以下产品需求生成5个内容选题，编号为选题1-5。每个选题必须包含：选题标题、内容方向、内容框架、适合平台、传播亮点。5个选题要有明显差异化。直接输出5个完整选题，不要提问。\n\n产品需求：新款磁吸墨镜夹片，一秒变墨镜，适合开车通勤人群，主打便携时尚，价格99-199元"}
        ],
        "max_tokens": max_tokens
    }
    req = urllib.request.Request(url, data=json.dumps(payload).encode('utf-8'), headers={
        'Content-Type': 'application/json',
        'Authorization': 'Bearer ' + api_key
    })
    try:
        resp = urllib.request.urlopen(req, timeout=60)
        body = json.loads(resp.read().decode('utf-8'))
        content = body.get('choices', [{}])[0].get('message', {}).get('content', '')
        print(f"max_tokens={max_tokens}, sys_len={system_prompt_len}: SUCCESS, len={len(content)}")
    except urllib.error.HTTPError as e:
        print(f"max_tokens={max_tokens}, sys_len={system_prompt_len}: HTTP {e.code}")
    except Exception as e:
        print(f"max_tokens={max_tokens}, sys_len={system_prompt_len}: ERROR {e}")

# 测试不同参数组合
test(300, 1)
test(500, 1)
test(800, 1)
