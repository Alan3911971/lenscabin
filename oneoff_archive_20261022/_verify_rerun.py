# 线上验证：页面 200 + plRerun 已上线 + DELETE 404 生效
import http.cookiejar, urllib.request, urllib.parse, ssl, json, sys

BASE = 'https://lenscabin.com'
UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/154 Safari/537.36'
ctx = ssl._create_unverified_context()
cj = http.cookiejar.CookieJar()
op = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj),
                                 urllib.request.HTTPSHandler(context=ctx),
                                 urllib.request.ProxyHandler({}))
op.addheaders = [('User-Agent', UA)]


def post(path, data):
    body = urllib.parse.urlencode(data).encode()
    req = urllib.request.Request(BASE + path, data=body)
    req.add_header('Content-Type', 'application/x-www-form-urlencoded')
    return op.open(req, timeout=40)


def get(path):
    req = urllib.request.Request(BASE + path)
    return op.open(req, timeout=40)


def api(method, path, body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method)
    if data:
        req.add_header('Content-Type', 'application/json')
    try:
        r = op.open(req, timeout=90)
        return r.status, r.read().decode('utf-8', 'ignore')
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode('utf-8', 'ignore')


print('=== 登录 ===')
try:
    r = post('/merchant/login', {'username': 'sjdz', 'password': 'admin321'})
    html = r.read().decode('utf-8', 'ignore')
    print('login status', r.status, 'len', len(html))
except Exception as e:
    print('login failed:', e)
    sys.exit(1)

print('=== 页面（带 cache-bust）===')
st, page = api('GET', '/merchant/ai/pipeline?v=20261009-1904')
print('pipeline page status', st, 'len', len(page))
for k in ['plRerun', '重跑这一步', '重跑失败步骤', 'plGenProcess', 'plProcessBar', 'plTuneBox', 'plVideoBox']:
    print('  ' + k + ':', 'OK' if k in page else '缺失')

print('=== 任务列表 ===')
st, body = api('GET', '/merchant/api/ai/pipeline/list')
try:
    j = json.loads(body)
    print('list status', st, 'success', j.get('success'), '条数', len(j.get('data') or []))
except Exception as e:
    print('list parse fail', e, body[:200])

print('=== DELETE 不存在的任务（期望 404）===')
st, body = api('DELETE', '/merchant/api/ai/pipeline/NOTEXIST20261009')
print('status', st, 'body', body[:200])
