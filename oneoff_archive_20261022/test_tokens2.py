# 密钥已移除（2026-11-10），执行前请用环境变量注入，勿再写字面量
import json
import urllib.request
import urllib.error

url = "http://lingdie.com:20128/v1/chat/completions"
api_key = "__REDACTED_f5fc6470__"

def test(max_tokens, prompt_suffix):
    payload = {
        "model": "high-availability",
        "messages": [
            {"role": "system", "content": "你是眼镜行业的营销专家。直接输出结果，不要输出任何思考过程。"},
            {"role": "user", "content": "请为以下产品需求生成5个内容选题，编号为选题1-5。每个选题必须包含：选题标题、内容方向、内容框架、适合平台、传播亮点。5个选题要有明显差异化。直接输出5个完整选题，不要提问。" + prompt_suffix + "\n\n产品需求：渐进多焦点镜片，一副眼镜搞定看远看近，适合中老年和长时间办公人群，主打舒适清晰，价格399-899元"}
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
        has_think = '<think>' in content
        has_5 = content.count('选题') >= 5
        print(f"max_tokens={max_tokens}, think={has_think}, 选题数>={has_5}, len={len(content)}")
        print("结尾:", content[-80:].replace(chr(10), ' '))
    except urllib.error.HTTPError as e:
        print(f"max_tokens={max_tokens}: HTTP {e.code}")
    except Exception as e:
        print(f"max_tokens={max_tokens}: ERROR {e}")

test(500, "")
test(600, "")
test(600, "注意：整体控制在400字以内，每个选题精炼为2-3行，不要长篇大论。")
