# -*- coding: utf-8 -*-
"""验证 /merchant/api/board/stats 的两个维度（全厂 / 单门店）。"""
import json
import subprocess

subprocess.run(['rm', '-f', '/tmp/lc_b5.txt'])
subprocess.run(['curl', '-s', '-c', '/tmp/lc_b5.txt', '-X', 'POST',
                '-d', 'username=sjdz&password=admin321', '-o', '/dev/null',
                'http://127.0.0.1:8090/merchant/login'])


def get(url):
    j = subprocess.run(['curl', '-s', '-b', '/tmp/lc_b5.txt', '--max-time', '25', url],
                       capture_output=True, text=True).stdout
    return json.loads(j)


for label, url in [('全厂汇总', 'http://127.0.0.1:8090/merchant/api/board/stats'),
                   ('单门店 storeId=1', 'http://127.0.0.1:8090/merchant/api/board/stats?storeId=1')]:
    d = get(url)
    print('=====', label, '=====')
    print('success =', d.get('success'), '| scope =', json.dumps(d.get('scope'), ensure_ascii=False))
    k = d['kpi']
    print('KPI: 今日订单=%s 在线门店=%s 在岗导购=%s 试戴机=%s 在售商品=%s'
          % (k['今日订单数'][0], k['在线门店'][0], k['在岗导购'][0], k['试戴机在线'][0], k['在售商品'][0]))
    print('排行 keys =', list(d['ranks'].keys()))
    for rid in ('storeRank', 'tryRank', 'guideRank', 'contentRank', 'stockAlert'):
        v = d['ranks'].get(rid)
        print('  %s -> %s' % (rid, (str(v[0])[:70] + ' ...(%d)' % len(v)) if v else 'null'))
    print('表格 keys =', {kk: (len(vv) if vv else 0) for kk, vv in d['tables'].items()})
    print('图表 keys =', list(d['charts'].keys()))
    print('  chartChannel =', json.dumps(d['charts']['chartChannel'], ensure_ascii=False)[:180])
    print('  chartRefund  =', json.dumps(d['charts']['chartRefund'], ensure_ascii=False)[:180])
    print('  chartTrend   =', json.dumps(d['charts']['chartTrend'], ensure_ascii=False)[:200])
    print()
