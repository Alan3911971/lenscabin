# -*- coding: utf-8 -*-
"""把 GEO 监测页残留的「活动效果」假数据改成真实未接入状态（不动版式）。"""
import io, re, sys

p = 'mod-merchant/src/main/resources/templates/merchant/ai/monitor.html'
s = io.open(p, encoding='utf-8').read()

pairs = [
    ('<div style="font-size:28px;font-weight:700;color:var(--text);">3</div>\n'
     '                        <div style="font-size:12px;color:#16a34a;margin-top:8px;">本月新增 1 个</div>',
     '<div style="font-size:28px;font-weight:700;color:var(--text);">—</div>\n'
     '                        <div style="font-size:12px;color:var(--text-3);margin-top:8px;">未接入广告投放</div>'),
    ('<div style="font-size:28px;font-weight:700;color:var(--text);">28.4万</div>\n'
     '                        <div style="font-size:12px;color:#16a34a;margin-top:8px;">↑ 12.3% 较上周</div>',
     '<div style="font-size:28px;font-weight:700;color:var(--text);">—</div>\n'
     '                        <div style="font-size:12px;color:var(--text-3);margin-top:8px;">未接入广告投放</div>'),
    ('<div style="font-size:28px;font-weight:700;color:var(--text);">6,215</div>\n'
     '                        <div style="font-size:12px;color:#16a34a;margin-top:8px;">↑ 8.1% 较上周</div>',
     '<div style="font-size:28px;font-weight:700;color:var(--text);">—</div>\n'
     '                        <div style="font-size:12px;color:var(--text-3);margin-top:8px;">未接入广告投放</div>'),
    ('<div style="font-size:28px;font-weight:700;color:var(--text);">2.9%</div>\n'
     '                        <div style="font-size:12px;color:#16a34a;margin-top:8px;">↑ 0.3% 较上周</div>',
     '<div style="font-size:28px;font-weight:700;color:var(--text);">—</div>\n'
     '                        <div style="font-size:12px;color:var(--text-3);margin-top:8px;">未接入广告投放</div>'),
]
for a, b in pairs:
    if a not in s:
        sys.exit('MISS: ' + a[:40])
    s = s.replace(a, b, 1)

# 活动效果表 tbody -> 空态（6 列）
i = s.index('活动效果统计')
thead_end = s.index('</thead>', i)
tbody_start = s.index('<tbody>', thead_end) + len('<tbody>')
tbody_end = s.index('</tbody>', tbody_start)
empty = ('\n                            <tr><td colspan="6" style="padding:20px 0;text-align:center;'
         'color:var(--text-3);font-size:13px;">暂未接入广告投放，无活动数据可统计</td></tr>\n                        ')
s = s[:tbody_start] + empty + s[tbody_end:]

io.open(p, 'w', encoding='utf-8', newline='').write(s)
print('OK')
