import urllib.request
import http.cookiejar
import json
import sys

# 登录
cj = http.cookiejar.CookieJar()
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))
login_data = urllib.parse.urlencode({'username': 'sjdz', 'password': 'admin321'}).encode()
try:
    resp = opener.open('http://localhost:8090/merchant/login', login_data, timeout=10)
    print("Login status:", resp.status)
except Exception as e:
    print("Login error:", e)

# 调用AI接口
data = json.dumps({
    'agentType': 'MARKETING_VIRAL_TITLE',
    'userInput': '帮我生成3个小红书爆款标题，主题是学生开学季配防蓝光眼镜',
    'sessionId': 'test123',
    'history': [],
    'maxTokens': 1000,
    'context': {'storeId': 1, 'userId': 1, 'username': 'sjdz', 'userRole': 'MANAGER'}
}).encode()

req = urllib.request.Request(
    'http://localhost:8090/merchant/api/ai/chat',
    data=data,
    headers={'Content-Type': 'application/json'}
)

try:
    print("Calling AI API...")
    resp = opener.open(req, timeout=120)
    result = resp.read().decode()
    print("AI Response status:", resp.status)
    print("AI Response:", result[:3000])
except Exception as e:
    print("AI API error:", e)
    import traceback
    traceback.print_exc()
