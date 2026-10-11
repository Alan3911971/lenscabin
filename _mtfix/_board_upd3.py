# -*- coding: utf-8 -*-
import json, io, time, sys
sys.stdout.reconfigure(encoding='utf-8')
p = 'task_board.lenscabin.json'
d = json.load(io.open(p, encoding='utf-8'))

for t in d['tasks']:
    if t.get('id') == 'LC-MEITUAN-BIND-1011':
        t['status'] = 'fixed_deployed'
        t['progress'] = 100
        t['note'] = ('已修复上线。scan_bind.py launch args 抽成 _launch_args，'
                     'if platform==\'美团\' 追加 --no-zygote；备份 scan_bind.py.bak-nz-20261011-223634；'
                     'py_compile 通过；70291->70655。用生产脚本本身跑并 import -window root 截图验证：页面正常渲染。'
                     '正常页 DOM: #phoneNumInput/#codeInput/#inputChecked/#iloginBtn，无二维码。'
                     '「身份核实」页=风控页(短时高频触发)，非正常流程。'
                     '注：scan_bind.py 由 Java exec 按需拉起，改文件即生效，无需重启服务。')
        t['tags'] = list(set(t.get('tags', []) + ['扫码', '美团', 'scan_bind', 'no-zygote']))

new_task = {
    "id": "LC-NOVNC-IME-1011",
    "title": "noVNC 远程桌面打不出中文（服务器无任何中文输入法）",
    "status": "pending_user_choice",
    "progress": 0,
    "note": ("实查：ibus/fcitx/uim 全无，GTK/Qt 输入法模块目录为空，无任何拼音包；中文能显示(DroidSansFallback)但打不进。"
             "noVNC 只转发原始按键，输入法合成在本地窗口内完成；x11vnc 未开 -clip，剪贴板也不通。"
             "推荐方案A：不走键盘，用 Playwright page.keyboard.insert_text() 注入 Unicode 到当前聚焦输入框"
             "（复用 writeMark(\"phone_<slot>.txt\") 文件通道，加 text_<slot>.txt）。"
             "方案B：装 fcitx5+拼音（Xvfb+x11vnc 下 Chromium 用 IME 极不稳，风险高）。"
             "方案C：先不动（美团正常流程只需手机号+验证码）。等用户选 A/B/C。"),
    "owner": "workbuddy-agent",
    "priority": "p1",
    "tags": ["扫码", "美团", "noVNC", "输入法"]
}
if not any(t.get('id') == 'LC-NOVNC-IME-1011' for t in d['tasks']):
    d['tasks'].append(new_task)

d['updated_at'] = time.strftime('%Y-%m-%d %H:%M:%S')
if isinstance(d.get('notes'), str):
    d['notes'] = ('[2026-10-11 22:55 by workbuddy-agent] LC-MEITUAN-BIND-1011 已修复上线：'
                  'scan_bind.py 按平台(美团)追加 --no-zygote，无需重启服务，已截图验证页面正常渲染。'
                  '新开 LC-NOVNC-IME-1011：noVNC 打不出中文=服务器无输入法，等用户选 A(脚本注入)/B(装输入法)/C(不做)。')

io.open(p, 'w', encoding='utf-8').write(json.dumps(d, ensure_ascii=False, indent=2))
print('OK tasks=', len(d['tasks']))
for t in d['tasks'][-2:]:
    print(' ', t['id'], t['status'])
