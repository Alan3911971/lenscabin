# -*- coding: utf-8 -*-
"""任务板更新：二次部署完成 + 美团绑定根因（待确认）。"""
import json
import sys
from datetime import datetime

sys.stdout.reconfigure(encoding='utf-8')

F = 'task_board.lenscabin.json'
d = json.load(open(F, encoding='utf-8'))

NOTE = (
    "\n[2026-10-11 22:35 workbuddy-agent] ① LC-MEMBER-1011 **二次部署完成**："
    "只热补丁替换 member.html（条目 565->565、零丢失），22:21:13 重启，active/200，"
    "线上 curl 页面 50732 字节（修复前 45331 被截断），Playwright 真实登录后台验证："
    "6 名真实员工渲染、「共 6 名成员」、假人张运营不在列表、点「微信绑定」Tab 正常、零报错。"
    "② 用户报「美团创作者中心绑定打不开 https://czz.meituan.com/new/login」已定位根因："
    "**不是网站问题**（本机浏览器 200 正常、服务器 curl 200/0.12s），是**服务端 Chromium 渲染进程崩溃**"
    "（Page crashed / Target crashed，dmesg Compositor trap int3）。13 组参数矩阵里只有 "
    "**--no-zygote**（或 --single-process --no-zygote）能正常打开；--no-zygote 下页面 title 正常、"
    "手机号可填、「发送验证码」按钮在（未点击，避免真发短信）。"
    "★ 修复方案已备好：给 scan_bind.py 的 launch args 按平台给美团加 --no-zygote（最小影响面），"
    "**等用户确认后改**（当前仅只读排查，未动任何生产文件）。详见踩坑日志。"
)

d['notes'] = d.get('notes', '') + NOTE

for t in d['tasks']:
    if str(t.get('id', '')).upper().startswith('LC-MEMBER'):
        t['status'] = 'done'
        t['note'] = ('二次部署完成并线上真实演示通过（6 真实员工/共 6 名成员/微信绑定 Tab）。'
                     '首版因 Thymeleaf [[ 吞噬未生效，已修并重新部署')
        print('任务置 done:', t.get('id'))

d['tasks'].append({
    'id': 'LC-MEITUAN-BIND-1011',
    'title': '美团创作者中心绑定打不开：服务端 Chromium 渲染进程崩溃',
    'status': 'root_cause_found_pending_confirm',
    'note': '根因=Chromium 默认 zygote 下渲染进程崩溃；--no-zygote 可解，已用 13 组矩阵验证；'
            '修复方案=scan_bind.py launch args 按平台加 --no-zygote，等用户确认',
    'owner': 'workbuddy-agent',
})
print('新增任务 LC-MEITUAN-BIND-1011')

d['updated_at'] = datetime.now().strftime('%Y-%m-%dT%H:%M:%S+08:00')
json.dump(d, open(F, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
print('任务总数 =', len(d['tasks']))
