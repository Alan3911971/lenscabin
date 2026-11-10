# 密钥已移除（2026-11-10），执行前请用环境变量注入，勿再写字面量
import urllib.request
import json

# 模拟营销Agent的长系统提示词
system_prompt = "【标题公式库】\n1.数字型：3个选镜框的误区，90%的人都中招了\n2.疑问型：为什么你的眼镜总是戴着不舒服？\n3.对比型：100元眼镜和1000元眼镜到底差在哪？\n4.痛点型：高度近视选镜片，这3点不注意白花钱\n5.利益型：这样配眼镜，立省500元还更专业\n6.悬念型：验光师不会告诉你的5个配镜秘密\n7.场景型：面试戴什么眼镜？HR说这款加分\n8.人群型：学生党配镜攻略，300元搞定全套\n9.反常识型：眼镜不是越戴度数越深，是你没注意这几点\n10.清单型：2026年防蓝光镜片选购清单，建议收藏\n\n【平台适配】\n- 小红书：emoji+关键词+情绪词，15-20字\n- 公众号：悬念+利益，20-30字\n- 抖音：冲突+悬念，10-15字\n- 电商：关键词+卖点+信任"

user_input = "【用户需求】\n帮我生成3个小红书爆款标题，主题是学生开学季配防蓝光眼镜\n\n"

data = json.dumps({
    "model": "high-availability",
    "messages": [
        {"role": "system", "content": system_prompt},
        {"role": "user", "content": user_input}
    ],
    "max_tokens": 1000,
    "temperature": 0.7,
    "stream": False
}).encode()

print("Request body size:", len(data), "bytes")

req = urllib.request.Request(
    "http://lingdie.com:20128/v1/chat/completions",
    data=data,
    headers={
        "Content-Type": "application/json",
        "Authorization": "Bearer __REDACTED_f5fc6470__"
    }
)

try:
    resp = urllib.request.urlopen(req, timeout=60)
    print("Status:", resp.status)
    result = json.loads(resp.read().decode())
    print("Content:", result["choices"][0]["message"]["content"][:500])
except urllib.error.HTTPError as e:
    print("HTTP Error:", e.code)
    print("Response:", e.read().decode()[:1000])
except Exception as e:
    print("Error:", e)
