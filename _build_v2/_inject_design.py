# -*- coding: utf-8 -*-
import shutil, os

PAGES = ['products','brand-story','cart','member','login','product','checkout',
         'orders','order','addresses','profile','after-sale','discover',
         'new-launch','fission','fission-member']
LINK = '<link rel="stylesheet" href="/css/design-system.css?v=20261022">'
ROOT = '/www/wwwroot/lenscabin.com'

ok = 0; skip = 0; fail = 0
for pg in PAGES:
    path = os.path.join(ROOT, pg + '.html')
    if not os.path.exists(path):
        print(f'{pg}: FILE NOT FOUND'); fail += 1; continue
    h = open(path, encoding='utf-8').read()
    if 'design-system.css' in h:
        print(f'{pg}: already has link, skip'); skip += 1; continue
    idx = h.find('</head>')
    if idx < 0:
        print(f'{pg}: no </head>'); fail += 1; continue
    # 备份
    bak = path + '.bak-design-20261022'
    if not os.path.exists(bak):
        shutil.copy2(path, bak)
    # 注入
    h = h[:idx] + LINK + '\n' + h[idx:]
    open(path, 'w', encoding='utf-8').write(h)
    # 校验
    h2 = open(path, encoding='utf-8').read()
    if 'design-system.css' in h2:
        print(f'{pg}: OK ({len(h2)}B)'); ok += 1
    else:
        print(f'{pg}: VERIFY FAILED'); fail += 1

print(f'\n注入完成: OK={ok} skip={skip} fail={fail}')
