# -*- coding: utf-8 -*-
"""服务器端验证：服务状态 + /merchant/api/board/stats 返回结构。"""
import json
import subprocess

out = subprocess.run(['systemctl', 'is-active', 'lenscabin-merchant'],
                     capture_output=True, text=True).stdout.strip()
print('service =', out)
log = '/opt/lenscabin/logs/lenscabin-merchant/spring.log'
tail = subprocess.run(['tail', '-n', '400', log], capture_output=True, text=True).stdout
started = [l for l in tail.splitlines() if 'Started MerchantApplication' in l]
print('last started:', started[-1] if started else 'NONE')
errs = [l for l in tail.splitlines() if ' ERROR ' in l]
print('ERROR 行数 =', len(errs))
for l in errs[-3:]:
    print('  ', l[:150])

subprocess.run(['rm', '-f', '/tmp/lc_b4.txt'])
r = subprocess.run(['curl', '-s', '-c', '/tmp/lc_b4.txt', '-X', 'POST',
                    '-d', 'username=sjdz&password=admin321', '-o', '/dev/null',
                    '-w', '%{http_code}', 'http://127.0.0.1:8090/merchant/login'],
                   capture_output=True, text=True)
print('login =', r.stdout)
j = subprocess.run(['curl', '-s', '-b', '/tmp/lc_b4.txt', '--max-time', '20',
                    'http://127.0.0.1:8090/merchant/api/board/stats'],
                   capture_output=True, text=True).stdout
try:
    d = json.loads(j)
    print('success =', d.get('success'))
    print('chartTrend =', json.dumps(d['charts']['chartTrend'], ensure_ascii=False)[:300])
    print('orderTable[0] =', d['tables']['orderTable'][0])
    print('kpi keys =', list(d['kpi'].keys()))
except Exception as e:
    print('PARSE_ERR', e, j[:300])
