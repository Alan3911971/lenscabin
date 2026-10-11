# -*- coding: utf-8 -*-
"""验证大屏接口里枚举已中文化（订单类型 / 订单来源）。"""
import json
import subprocess
import sys

sys.stdout.reconfigure(encoding='utf-8')

BASE = 'http://127.0.0.1:8090'
CJ = '/tmp/lc_zh.txt'

subprocess.run(['rm', '-f', CJ], check=False)
subprocess.run(['curl', '-s', '-c', CJ, '-X', 'POST', '-d',
                'username=sjdz&password=admin321', '-o', '/dev/null',
                BASE + '/merchant/login'], check=False)


def api(path):
    r = subprocess.run(['curl', '-s', '-b', CJ, '--max-time', '20', BASE + path],
                       capture_output=True, text=True)
    return json.loads(r.stdout)


for q in ['', '?storeId=1']:
    d = api('/merchant/api/board/stats' + q)
    c = d['charts']
    print('--- /board/stats%s ---' % q)
    print('  chartOrderType :', json.dumps(c['chartOrderType'].get('items'), ensure_ascii=False))
    print('  chartChannel   :', json.dumps(c['chartChannel'].get('items'), ensure_ascii=False))
    row = (d['tables'].get('orderTable') or [{}])[0]
    print('  订单表首行 type/source :', row.get('type'), '/', row.get('source'))
