# -*- coding: utf-8 -*-
"""把「大屏口径回调」登记到任务板并追加协作 notes。"""
import json
import sys

sys.stdout.reconfigure(encoding='utf-8')
P = 'task_board.lenscabin.json'
d = json.load(open(P, encoding='utf-8'))

note = ('[2026-10-11 17:05 workbuddy-agent] LC-BOARD-FALLBACK-1011 完成并部署。'
        '① 口径回调（用户定版）：「没有真实数据来源的模块 → 沿用原版演示数据」，不再置「—」/遮罩；'
        '角标改「真实数据（部分为示例）」+ 各模块 title 标注。规矩新增 50 条并修订 49 条。'
        '② 顺带修：新增 zh(col) 把库内英文枚举中文化（NORMAL→普通订单 / WALK_IN→到店散客 / '
        'GUIDE→导购开单 / ONLINE→线上订单 / AGENT→智能体 / STORE→门店订单），用于订单类型/来源饼图与订单表格。'
        '③ 部署：jar 热补丁，备份 bak-pre-boardv5/v6；最终 jar md5 3aa5a80df159f03955a52cf88f3d8167，零 ERROR；'
        '线上实测遮罩图表数 0。'
        '★给其他会话：改这两个大屏模板请用 _patch_board_toggle.py 幂等替换（哨兵 BOARD_TOGGLE_START/END）；'
        '真实模式回落演示数据是有意为之，不要「修正」成置空。')
d['notes'] = d.get('notes', '') + '\n' + note
d['updated_at'] = '2026-10-11T17:05:00+08:00'

for t in d['tasks']:
    if t['id'] == 'LC-BOARD-FALLBACK-1011':
        break
else:
    d['tasks'].append({
        'id': 'LC-BOARD-FALLBACK-1011',
        'title': '大屏口径回调：无真实数据的模块沿用演示数据（+枚举中文化）',
        'status': 'done', 'progress': 100, 'priority': 'P0',
        'notes': '2026-10-11 17:05 完成并部署，见 notes'})

json.dump(d, open(P, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
from collections import Counter
print('updated_at', d['updated_at'], '| 任务', Counter(t['status'] for t in d['tasks']))
