"""门店 App 导航静态核对器（可复跑，只读）。

真源：_tmp_app_audit_1112/storeapp/（从生产 /www/wwwroot/lenscabin.com/storeapp 取回的副本）
输出：_tmp_app_audit_1112/nav-check.json + 人读摘要

核对：
  - 5 个 SPA 物理页的 data-go 元素总数 / 全局去重 go 数
  - screens.js 的 NAV_SCREENS 登记屏数
  - 每个 (页, go) 的目标物理页是否真实存在 s-<id> 屏
  - #s-all 目录屏内的入口数 / 去重 go / BATCH3(未实现) 数
  - 经营页 hub 卡片的标题 ↔ data-go 对应关系
"""
import json, re, pathlib, collections

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = ROOT / '_tmp_app_audit_1112' / 'storeapp'
OUT = ROOT / '_tmp_app_audit_1112' / 'nav-check.json'

if not BASE.is_dir():
    raise SystemExit('缺少生产真源副本: %s' % BASE)

sj = (BASE / 'screens.js').read_text(encoding='utf-8')
NAV = json.loads(re.search(r'var NAV_SCREENS\s*=\s*(\{.*?\});', sj, re.S).group(1))
bj = (BASE / 'page-biz.js').read_text(encoding='utf-8')


def keys(name):
    m = re.search(r'var ' + name + r'\s*=\s*\{(.*?)\};', bj, re.S)
    return sorted(set(re.findall(r'(\w+)\s*:\s*1', m.group(1)))) if m else []


READY, BATCH2, BATCH3 = keys('READY'), keys('BATCH2'), keys('BATCH3')
htmls = {p.name: p.read_text(encoding='utf-8', errors='replace') for p in BASE.glob('*.html')}
screens = {n: set(re.findall(r'id="s-([^"]+)"', t)) for n, t in htmls.items()}

SPA = ['home.html', 'goods.html', 'orders.html', 'biz.html', 'ai.html']
per_page = {}
all_go = set()
for n in SPA:
    gos = re.findall(r'data-go="([^"]+)"', htmls[n])
    per_page[n] = {'elements': len(gos), 'unique_go': len(set(gos)),
                   'go': sorted(set(gos))}
    all_go |= set(gos)

# (页, go) 目标屏存在性
targets = []
for n in SPA:
    for go in per_page[n]['go']:
        e = NAV.get('s-' + go)
        if not e:
            targets.append({'page': n, 'go': go, 'status': 'NOT_REGISTERED'})
            continue
        t = (go + '.html') if e['tab'] == 'c' else e['page']
        if t not in htmls:
            targets.append({'page': n, 'go': go, 'status': 'PAGE_MISSING', 'target': t})
        elif go not in screens[t]:
            targets.append({'page': n, 'go': go, 'status': 'SCREEN_MISSING', 'target': t})
        else:
            targets.append({'page': n, 'go': go, 'status': 'OK', 'target': t})

# 全部功能目录
biz = htmls['biz.html']
m = re.search(r'<div class="screen" id="s-all"(.*?)(?=<div class="screen" id="s-|\Z)', biz, re.S)
dir_block = m.group(1) if m else ''
dir_gos = re.findall(r'data-go="([^"]+)"', dir_block)
dir_batch3 = sorted({g for g in set(dir_gos) if g in BATCH3})
dir_ready = sorted({g for g in set(dir_gos) if g in READY})

# 经营页 hub 卡片
hubs = []
for go, title in re.findall(r'<div class="hub" data-go="([^"]+)"[^>]*>\s*<div class="hh"><b>([^<]+)</b>', biz):
    dest = NAV.get('s-' + go, {})
    page = (go + '.html') if dest.get('tab') == 'c' else dest.get('page', '?')
    t = htmls.get(page, '')
    mm = re.search(r'<div class="screen"[^>]*id="s-' + re.escape(go) + r'"[^>]*>\s*<div class="topbar">(.*?)</div>', t, re.S)
    h1 = re.search(r'<h1>([^<]+)</h1>', mm.group(1)) if mm else None
    hubs.append({'title': title.strip(), 'go': go, 'target_page': page,
                 'landing_title': h1.group(1) if h1 else '(无 h1)'})

result = {
    'source': str(BASE),
    'spa_pages': SPA,
    'data_go_elements_total': sum(v['elements'] for v in per_page.values()),
    'unique_go_global': len(all_go),
    'nav_screens_registered': len(NAV),
    'per_page': per_page,
    'target_pairs': len(targets),
    'target_abnormal': [t for t in targets if t['status'] != 'OK'],
    'catalog': {'elements': len(dir_gos), 'unique_go': len(set(dir_gos)),
                'batch3_go': dir_batch3, 'batch3_count': len(dir_batch3),
                'ready_count': len(dir_ready)},
    'batch': {'READY': len(READY), 'BATCH2': len(BATCH2), 'BATCH3': len(BATCH3),
              'BATCH3_keys': BATCH3},
    'hubs': hubs,
    'home_staff_entries': len(re.findall(r'data-go="staff"', htmls['home.html'])),
}
OUT.write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding='utf-8')

print('SPA 页 data-go 元素总数 =', result['data_go_elements_total'])
print('全局去重 go =', result['unique_go_global'])
print('NAV_SCREENS 登记屏 =', result['nav_screens_registered'])
for n, v in per_page.items():
    print('  %-12s 元素=%-4d 去重go=%d' % (n, v['elements'], v['unique_go']))
print('(页,go) 目标对 =', result['target_pairs'], '异常 =', len(result['target_abnormal']))
print('#s-all 目录 元素=%d 去重go=%d BATCH3=%d READY=%d' % (
    result['catalog']['elements'], result['catalog']['unique_go'],
    result['catalog']['batch3_count'], result['catalog']['ready_count']))
print('批次清单 READY=%d BATCH2=%d BATCH3=%d' % (
    result['batch']['READY'], result['batch']['BATCH2'], result['batch']['BATCH3']))
print('经营页 hub:')
for h in hubs:
    print('  %-14s data-go=%-10s -> %-12s 落屏标题=%s' % (
        h['title'], h['go'], h['target_page'], h['landing_title']))
print('home.html 中 data-go="staff" 入口数 =', result['home_staff_entries'])
print('写出', OUT)
