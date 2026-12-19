# -*- coding: utf-8 -*-
"""大屏第四步：清掉面板内 mini-value 与带数字的 tag 初值，避免加载前闪假数字。"""
import re

FILES = [
    'mod-merchant/src/main/resources/templates/merchant/merchant-board-fullscreen.html',
    'mod-merchant/src/main/resources/templates/merchant/store-board-fullscreen.html',
]

RE_MINI = re.compile(r'(<div class="mini-value">)([^<]*)(</div>)')
RE_TAG = re.compile(r'(<span class="tag tag-[a-z]+">)([^<]*\d[^<]*)(</span>)')

for p in FILES:
    s = open(p, 'rb').read().decode('utf-8')
    n_mini = len(RE_MINI.findall(s))
    n_tag = len(RE_TAG.findall(s))
    s = RE_MINI.sub(lambda m: m.group(1) + '\u2014' + m.group(3), s)
    s = RE_TAG.sub(lambda m: m.group(1) + '\u6682\u65e0\u6570\u636e' + m.group(3), s)
    open(p, 'wb').write(s.encode('utf-8'))
    print('%-32s mini=%d tag=%d' % (p.split('/')[-1], n_mini, n_tag))

print()
for p in FILES:
    s = open(p, 'rb').read().decode('utf-8')
    # 复检：还有没有「数字型」残留
    left_mini = [m for m in RE_MINI.finditer(s) if m.group(2).strip() not in ('\u2014',)]
    left_tag = [m for m in RE_TAG.finditer(s)]
    print('%-32s 残留 mini=%d 残留tag=%d' % (p.split('/')[-1], len(left_mini), len(left_tag)))
