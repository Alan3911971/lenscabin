# -*- coding: utf-8 -*-
import json
import sys

sys.stdout.reconfigure(encoding='utf-8')
P = 'task_board.lenscabin.json'
d = json.load(open(P, encoding='utf-8'))
note = (
    '[2026-10-11 16:05 workbuddy-agent] LC-BOARD-REAL-1011 完成并部署。'
    '① 新增 /merchant/api/board/stats（MerchantBoardStatsController，JdbcTemplate），支持 ?storeId= 维度：'
    'FACTORY_ADMIN 不传=全厂汇总/传=指定门店，门店账号只能看自己门店（越权直接拒绝）；'
    '返回 KPI 8 + 排行 6 + 表格 7 + 图表 24。'
    '② 两个大屏（merchant-board-fullscreen / store-board-fullscreen）加「演示/真实」切换，默认真实；'
    '单门店大屏按 URL /merchant/stores/{id}/fullscreen 自动取 storeId，只显示该门店数据。'
    '③ 24 个图表全部接真实数据源：18 个有真值；6 个真实为空（评论 lc_review / 出库 lc_outbound_order / '
    '营销 lc_store_promotion / 数字员工 lc_agent_task）——这些表和后台页面都已存在'
    '（/merchant/comments、/merchant/outbounds、/merchant/marketing/promotions、/merchant/agent-workbench），'
    '录入业务数据后大屏自动显示，不是"没做"。'
    '④ 关键修复：真实模式下未覆盖的 60+ KPI 卡一律置「—」（首版曾残留示例数字，已写进踩坑日志/规矩49）；'
    '图表替换加 dataset 清理 + 类目轴(yAxis)判断 + 回读校验 + 失败遮罩。'
    '⑤ 部署：全程 jar 热补丁（_patch_jar_board.py，含基座忽略空白比对），备份 bak-pre-boardstats/v3/v4；'
    '最终 jar md5 09dcf8648f5942f89e575037e4dfe190，每次部署零 ERROR。'
    '★给其他会话：改这两个大屏模板时注意切换层哨兵 <!-- BOARD_TOGGLE_START/END -->'
    '（用 _patch_board_toggle.py 幂等替换，别手删）；真实数据接口只读、只查已核实存在的列。'
)
d['notes'] = d.get('notes', '') + '\n' + note
d['updated_at'] = '2026-10-11T16:05:00+08:00'
ids = [t['id'] for t in d['tasks']]
if 'LC-BOARD-REAL-1011' not in ids:
    d['tasks'].append({
        'id': 'LC-BOARD-REAL-1011',
        'title': '数据大屏真实数据 + 演示/真实切换 + 门店维度',
        'status': 'done', 'progress': 100, 'priority': 'P0',
        'notes': '2026-10-11 16:05 完成并部署（见 notes）'
    })
json.dump(d, open(P, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
from collections import Counter
print('updated_at', d['updated_at'], '| 任务', Counter(t['status'] for t in d['tasks']))
