# -*- coding: utf-8 -*-
"""把两个大屏模板里写死的 KPI 数值/副标题清成「—/暂无数据来源」。

真实值由页面 JS 从 /merchant/api/board/stats 填入；没有真值的卡片保持「—」，
不再先用演示数字顶住。纯文本替换，不改 class / 结构 / 样式。
"""
import re
import shutil

FILES = [
    'mod-merchant/src/main/resources/templates/merchant/merchant-board-fullscreen.html',
    'mod-merchant/src/main/resources/templates/merchant/store-board-fullscreen.html',
]

DASH = '\u2014'                    # —
SUB = '\u6682\u65e0\u6570\u636e\u6765\u6e90'   # 暂无数据来源

RE_VAL = re.compile(r'(<div class="kpi-value"[^>]*>)(.*?)(</div>)', re.S)
RE_SUB = re.compile(r'(<div class="kpi-sub"[^>]*>)(.*?)(</div>)', re.S)

for p in FILES:
    shutil.copy(p, 'D:/devtools/_tmp/' + p.split('/')[-1] + '.bak')
    s = open(p, 'rb').read().decode('utf-8')

    n_val = len(RE_VAL.findall(s))
    n_sub = len(RE_SUB.findall(s))

    s = RE_VAL.sub(lambda m: m.group(1) + DASH + m.group(3), s)
    s = RE_SUB.sub(lambda m: m.group(1) + SUB + m.group(3), s)

    open(p, 'wb').write(s.encode('utf-8'))
    chk = open(p, 'rb').read().decode('utf-8')
    print('%-70s  kpi-value=%d  kpi-sub=%d' % (p.split('/')[-1], n_val, n_sub))
    # 复检：还有没有残留的金额/百分比
    left = re.findall(r'<div class="kpi-value"[^>]*>\s*[^<\u2014\s]', chk)
    print('    residual non-dash values:', len(left))
