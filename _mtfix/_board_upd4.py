# -*- coding: utf-8 -*-
"""更新任务板：美团绑定完成、梨视频修复完成、软键盘（页面内已上线）、phone 文件 bug 待部署"""
import io
import json
import sys
import time

sys.stdout.reconfigure(encoding='utf-8')
P = 'task_board.lenscabin.json'
d = json.load(io.open(P, encoding='utf-8'))
now = time.strftime('%Y-%m-%d %H:%M')


def upsert(tid, patch):
    for t in d['tasks']:
        if t.get('id') == tid:
            t.update(patch)
            return 'updated'
    d['tasks'].append(dict(id=tid, **patch))
    return 'added'


# 1) 美团绑定：最终完成（用户手动登录成功 + 手动登录检测补丁）
upsert('LC-MEITUAN-BIND-1011', {
    'status': 'done', 'progress': 100, 'priority': 'P0',
    'note': ('2026-10-11 23:1x 绑定成功：用户在自己 noVNC 画面里手动填码登录（账号 sugh_2001，'
             '「在线娱乐-熠火」），已落库 lc_platform_account id=20 MEITUAN/default ACTIVE/VALID。'
             '补丁：① scan_bind.py 加 _mt_finish()+is_logged_in() 前置检测 —— 用户手动登录后脚本能'
             '自己识别并保存登录态 + notify_java 落库（原先只干等验证码 600s 到超时，即"登录上了但没绑定"）；'
             '② --no-zygote 改全局默认（见 LC-PEAR-BIND-1011）；③ 软键盘浮层 page.on(\'load\') 自动重装。'
             '备份 scan_bind.py.bak-finish-20261011-231040 / .bak-kb-20261011-230419。')
})

# 2) 梨视频绑定：崩溃 + 三坑全部修复
upsert('LC-PEAR-BIND-1011', {
    'status': 'done', 'progress': 100, 'priority': 'P0',
    'note': ('2026-10-11 23:25 修复并实测出码。根因=与美团同一个：本机 Chromium 渲染进程 SIGTRAP 崩溃'
             '（Page.goto: Page crashed），而 --no-zygote 原先只给美团加 → 已改全局默认。'
             '外加三坑：① societylogin 是页面 load 后才挂上的函数，调用太早=not defined（改为轮询等待）；'
             '② 抓码前 _dismiss() 发 Escape 把微信弹层一起关掉（梨视频跳过）；'
             '③ 首页自带 App 下载码 qr160_download*.png 被 img[src*=qr] 抢先命中（选择器前置 + 过滤 download '
             '+ 解码语义校验）。实测抓到 https://open.weixin.qq.com/connect/confirm?uuid=021kUzKx4lPUkl2T。'
             '备份 scan_bind.py.bak-nzall-20261011-231456 / .bak-pear-20261011-231914 / .bak-pearqr-20261011-232509。')
})

# 3) 软键盘：页面内注入已上线，后台输入框待部署
upsert('LC-NOVNC-IME-1011', {
    'status': 'in_progress', 'progress': 60, 'priority': 'P1',
    'note': ('方案已定 = A（不走键盘，脚本直接注入 Unicode）。已完成（无需编译，改 py 即生效）：'
             'scan_bind.py 注入页面内中文浮层 #__lc_kb（_kb_install/_kb_sync），点词条 → '
             "document.execCommand('insertText') 写入当前聚焦输入框 + 派发 input/change 兼容 React；"
             '数据源 kb_<slot>.txt（词条列表）/ type_<slot>.txt（读到即注入后删除）；浮层随 page.on(\'load\') 重装。'
             '待办（需编译部署）：后台绑定弹窗加中文输入框 → POST 接口写 type_<slot>.txt，让用户能自己打字。')
})

# 4) phone 文件自我删除 bug：代码已改，待编译部署
upsert('LC-PHONE-FILE-1011', {
    'status': 'code_done_pending_deploy', 'progress': 80, 'priority': 'P1',
    'note': ('MerchantPlatformAccountController.scanStart 第 340 行写入 phone_<slot>.txt，'
             '同一次请求第 358 行 rm 清理列表里又含该文件 → 刚写的号被自己删掉，脚本 3 分钟等不到 → '
             'phone_required。用户实测美团两次都卡这里。已改为「先删旧号再写新号」并从 rm 链移除该项；'
             '需与下批一起编译部署（只动 MerchantPlatformAccountController.class）。')
})

d['updated_at'] = now
d['notes'] = (('[%s by workbuddy-agent] 美团绑定完成(用户手动登录成功, id=20)；梨视频修复'
               '(--no-zygote 全局化 + societylogin 等待 + 跳过 _dismiss + 过滤下载码)，实测出真微信码；'
               '页面内中文软键盘已上线；phone 文件自我删除 bug 代码已修待部署。') % now)

io.open(P, 'w', encoding='utf-8').write(
    json.dumps(d, ensure_ascii=False, indent=2))
print('BOARD_OK', now)
