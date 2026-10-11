# -*- coding: utf-8 -*-
"""验证 AI 中心接口（配置页 / 自动化页）。"""
import json
import subprocess
import sys

sys.stdout.reconfigure(encoding='utf-8')
BASE = 'http://127.0.0.1:8090'
CJ = '/tmp/lc_ai.txt'

subprocess.run(['rm', '-f', CJ], check=False)
subprocess.run(['curl', '-s', '-c', CJ, '-X', 'POST', '-d',
                'username=sjdz&password=admin321', '-o', '/dev/null', BASE + '/merchant/login'], check=False)


def get(path):
    r = subprocess.run(['curl', '-s', '-b', CJ, '--max-time', '25', BASE + path],
                       capture_output=True, text=True)
    try:
        return json.loads(r.stdout)
    except Exception:
        return {'_raw': r.stdout[:400]}


d = get('/merchant/api/ai/config')
print('=== /api/ai/config ===')
print('  success =', d.get('success'), '| error =', d.get('error'))
print('  brand.name =', (d.get('brand') or {}).get('name'), '| inited =', (d.get('brand') or {}).get('inited'))
print('  productStat =', d.get('productStat'))
ps = d.get('products') or []
print('  商品前 3 条:', json.dumps(ps[:3], ensure_ascii=False))
print('  prompts 条数 =', len(d.get('prompts') or []))
print('  model =', json.dumps(d.get('model'), ensure_ascii=False))

a = get('/merchant/api/ai/automation')
print('=== /api/ai/automation ===')
print('  success =', a.get('success'), '| error =', a.get('error'))
print('  tasks =', len(a.get('tasks') or []), '| history =', len(a.get('history') or []))
