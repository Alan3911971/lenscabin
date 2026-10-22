# 真实演示：放开一条失败任务 → 记录重跑前数据 → 真实调用 regenerate → 记录重跑后数据
import http.cookiejar, urllib.request, urllib.parse, urllib.parse as up, ssl, json, subprocess, sys, time

BASE = 'https://lenscabin.com'
TASK = 'CP886FEDCF'
SSH = ['ssh', '-i', r'C:\Users\Administrator\.ssh\lenscabin_5366_key', '-p', '5366',
       '-o', 'StrictHostKeyChecking=no', 'root@121.229.160.2']
UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/154 Safari/537.36'
ctx = ssl._create_unverified_context()
cj = http.cookiejar.CookieJar()
op = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj),
                                 urllib.request.HTTPSHandler(context=ctx),
                                 urllib.request.ProxyHandler({}))
op.addheaders = [('User-Agent', UA)]

FIELDS = ('task_id,status,current_step,step1_status,step2_status,step3_status,step4_status,step5_status,'
          'retry_count,last_error,video_status,publish_status,created_at,updated_at,deleted,'
          'step1_output,step2_output,step3_output')
KEYS = ['task_id', 'status', 'current_step', 'step1_status', 'step2_status', 'step3_status', 'step4_status',
        'step5_status', 'retry_count', 'last_error', 'video_status', 'publish_status', 'created_at',
        'updated_at', 'deleted', 'step1_output', 'step2_output', 'step3_output']


def sql(q):
    cmd = SSH + ['mysql -ulenscabin_com -p\'${DB_PASSWORD:CHANGE_ME_SEE_SERVER}\' lenscabin_com -B -N -e "%s" 2>/dev/null' % q]
    out = subprocess.run(cmd, capture_output=True, timeout=120)
    return out.stdout.decode('utf-8', 'ignore').strip()


def fetch_task():
    row = sql('SELECT %s FROM lc_ai_content_pipeline WHERE task_id=\'%s\'' % (FIELDS, TASK))
    vals = row.split('\t')
    d = dict(zip(KEYS, vals))
    return {
        'taskId': d['task_id'], 'status': d['status'], 'currentStep': int(d['current_step'] or 0),
        'step1Status': d['step1_status'], 'step2Status': d['step2_status'], 'step3Status': d['step3_status'],
        'step4Status': d['step4_status'], 'step5Status': d['step5_status'],
        'retryCount': int(d['retry_count'] or 0), 'lastError': d['last_error'],
        'videoStatus': d['video_status'], 'publishStatus': d['publish_status'],
        'createdAt': d['created_at'], 'updatedAt': d['updated_at'], 'deleted': d['deleted'],
        'step1Output': d['step1_output'], 'step2Output': d['step2_output'], 'step3Output': d['step3_output']
    }


def api(method, path, body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method)
    if data:
        req.add_header('Content-Type', 'application/json')
    try:
        r = op.open(req, timeout=180)
        return r.status, r.read().decode('utf-8', 'ignore')
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode('utf-8', 'ignore')


print('1) 放开任务可见性（deleted 1→0）')
print('  ', sql("UPDATE lc_ai_content_pipeline SET deleted=0 WHERE task_id='%s'" % TASK) or 'OK')

before = fetch_task()
print('2) 重跑前：', before['status'], '| currentStep', before['currentStep'],
      '| step2', before['step2Status'], '| step2字数', len(before['step2Output']))

body = urllib.parse.urlencode({'username': 'sjdz', 'password': 'admin321'}).encode()
req = urllib.request.Request(BASE + '/merchant/login', data=body)
req.add_header('Content-Type', 'application/x-www-form-urlencoded')
op.open(req, timeout=60)
print('3) 登录完成')

t0 = time.time()
st, resp = api('POST', '/merchant/api/ai/pipeline/%s/regenerate' % TASK, {'step': 2})
cost = round(time.time() - t0, 1)
print('4) 点击「重跑步骤2」→', st, '耗时', cost, 's')
try:
    j = json.loads(resp)
    d = j.get('data') or {}
    print('   success', j.get('success'), 'msg', j.get('message'),
          '| status', d.get('status'), '| step2Status', d.get('step2Status'),
          '| step2字数', len((d.get('step2Output') or '')))
except Exception as e:
    print('   parse fail', e, resp[:300])

after = fetch_task()
print('5) 重跑后：', after['status'], '| currentStep', after['currentStep'],
      '| step2', after['step2Status'], '| step2字数', len(after['step2Output']))
print('   step2 前 80 字：', after['step2Output'][:80].replace('\n', ' '))

json.dump({'before': before, 'after': after, 'http': st, 'cost': cost},
          open('_rerun_demo_data.json', 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
print('6) 已写 _rerun_demo_data.json')
