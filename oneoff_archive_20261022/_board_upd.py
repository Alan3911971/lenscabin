# -*- coding: utf-8 -*-
"""更新任务板：LC-MEMBER-1011 状态 + 本次重大踩坑通知其他会话。"""
import json
import sys

sys.stdout.reconfigure(encoding='utf-8')

F = 'task_board.lenscabin.json'
d = json.load(open(F, encoding='utf-8'))

NOTE = (
    "\n[2026-10-11 21:50 workbuddy-agent] LC-MEMBER-1011 成员管理页接真实数据：\n"
    "① 已完成：后端 /member 系列接口 + member.html 注入层 + 预览验证（6 真实员工、共 6 名成员、编辑/停用）。\n"
    "② 已于 21:49 用 jar 热补丁部署过一版（只替换 MerchantAiCenterController.class + member.html，"
    "条目 565->565 零丢失，未带任何别人的未提交改动）。\n"
    "③ ⚠ 该版线上**未生效**：注入 JS 里的裸 [[ 被 Thymeleaf 当内联表达式，从该处到文件尾整段被吞，"
    "页面仍是原版假数据（接口有真实数据、服务 active/200，但一个 fetch 都没发）。已定位并修复（map.push 写法），"
    "按规矩 27 等用户新的口头授权后做第二次部署。\n"
    "★ 给其他会话（重要）：**模板里禁止写紧邻的 [[，包括注释**；"
    "**静态预览页不经过 Thymeleaf，预览通过 ≠ 上线能用**；改模板后上线前必跑 _ThyCheck.java 离线渲染校验"
    "（详见规矩文档第 56 条、踩坑日志）。\n"
    "★ 编译锁当前由 LC-MEMBER-1011 持有（%TEMP%\\lenscabin_build.lock），第二次部署完成后释放。"
)

d['notes'] = d.get('notes', '') + NOTE

hit = 0
for t in d['tasks']:
    tid = str(t.get('id', ''))
    if 'MEMBER' in tid.upper() or 'member' in str(t.get('title', '')):
        t['status'] = 'code_done_pending_deploy_confirm'
        t['note'] = ('代码+预览已完成；21:49 已热补丁部署过一版但因 Thymeleaf [[ 吞噬未生效，'
                     '已修复，等用户新的口头授权后二次部署')
        hit += 1
        print('更新任务:', tid, t.get('title'))

if hit == 0:
    d['tasks'].append({
        'id': 'LC-MEMBER-1011',
        'title': '成员管理页接真实数据（lc_store_staff + lc_staff_wx_binding）',
        'status': 'code_done_pending_deploy_confirm',
        'note': '代码+预览完成；首版热补丁因 Thymeleaf [[ 吞噬未生效，已修，待二次部署授权',
        'owner': 'workbuddy-agent',
    })
    print('新增任务 LC-MEMBER-1011')

from datetime import datetime
d['updated_at'] = datetime.now().strftime('%Y-%m-%dT%H:%M:%S+08:00')

json.dump(d, open(F, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
print('任务板已更新，任务总数 =', len(d['tasks']))
