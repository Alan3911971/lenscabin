# -*- coding: utf-8 -*-
"""scan_bind.py 补丁 2（2026-10-10 第二轮）：把 is_logged_in 改为【正向证据】判定
在服务器上执行：python3 _patch_scan_bind2.py

问题：旧实现是反向排除法 ——「没有登录框、没有登录文案」就 return True（当作已登录）。
      于是凡是配了「首页」的平台（拼多多/钉钉/企业微信/飞书/豆瓣...）全被误判为已登录，
      脚本随即 notify_java 写出一条假的绑定记录（实测 PDD 中招，id=26）。

修法：只有看到【已登录的正向证据】才返回 True，否则一律 False（＝需要扫码）。
"""
import io
import sys

P = '/opt/lenscabin-ai-publisher/scan_bind.py'
s = io.open(P, encoding='utf-8').read()
orig = s
ok = True


def rep(old, new, tag):
    global s, ok
    if old not in s:
        print('MISS  ' + tag)
        ok = False
        return
    s = s.replace(old, new, 1)
    print('OK    ' + tag)


# 1) 追加两组常量
rep("""LOGIN_TEXTS = ['扫码登录', '手机号登录', '账号登录', '立即登录', '短信登录',
               '发送验证码', '创作者登录', '登录/注册', '登 录', '账号密码登录']""",
    """LOGIN_TEXTS = ['扫码登录', '手机号登录', '账号登录', '立即登录', '短信登录',
               '发送验证码', '创作者登录', '登录/注册', '登 录', '账号密码登录']
# 2026-10-10 新增：判定「已登录」必须看到的正向证据（出现任一才算已登录）
LOGIN_EVIDENCE_TEXTS = ['退出登录', '退出帐号', '退出账号', '登出', '注销',
                        '我的主页', '我的作品', '个人中心', '账号设置', '帐号设置',
                        '创作者中心', '创作中心', '内容管理', '作品管理', '发布作品',
                        '发布视频', '发布文章', '草稿箱', '数据概览', '数据中心']
# 已登录时常见的后台路径特征（配合正向证据使用，避免只看 URL 就下结论）
LOGGED_URL_MARKERS = ['creator', 'member.', 'studio', 'cp.kuaishou', '/platform/',
                      'dashboard', 'console', '/manage', 'mp.toutiao', 'channels.weixin']""",
    '新增正向证据常量')

# 2) 重写 is_logged_in
rep("""def is_logged_in(page):
    url = page.url.lower()
    for m in LOGIN_MARKERS:
        if m in url:
            return False
    try:
        body = page.evaluate('document.body ? document.body.innerText.slice(0,2000) : ""') or ''
        # 登录表单特征：手机号/验证码/邮箱/账号输入框出现即视为登录页（小红书/抖音等）
        try:
            login_inputs = page.locator(
                'input[placeholder*="手机" i], input[placeholder*="验证码" i], '
                'input[placeholder*="邮箱" i], input[placeholder*="账号" i], '
                'input[placeholder*="password" i], input[type="password"]'
            ).count()
        except Exception:
            login_inputs = 0
        if login_inputs > 0:
            return False
        for t in LOGIN_TEXTS:
            if t in body:
                return False
    except Exception:
        pass
    return True""",
    """def is_logged_in(page):
    \"\"\"是否已登录。2026-10-10 重写为【正向证据】判定。

    旧版是反向排除：没有登录 URL / 没有登录输入框 / 没有登录文案 就 return True。
    结果凡是配了「首页」的平台（首页自然没有登录框）全被判成已登录，
    notify_java 随即写入一条假绑定记录 —— 实测拼多多中招（写库 id=26）。
    现在必须看到登录态证据（退出入口/个人中心/创作者后台路径）才认可，否则一律视为未登录。
    \"\"\"
    url = page.url.lower()
    for m in LOGIN_MARKERS:
        if m in url:
            return False
    body = ''
    try:
        body = page.evaluate('document.body ? document.body.innerText.slice(0,3000) : ""') or ''
    except Exception:
        body = ''
    # 登录表单特征：手机号/验证码/邮箱/账号输入框出现即视为登录页（小红书/抖音等）
    try:
        login_inputs = page.locator(
            'input[placeholder*="手机" i], input[placeholder*="验证码" i], '
            'input[placeholder*="邮箱" i], input[placeholder*="账号" i], '
            'input[placeholder*="password" i], input[type="password"]'
        ).count()
    except Exception:
        login_inputs = 0
    if login_inputs > 0:
        return False
    for t in LOGIN_TEXTS:
        if t in body:
            return False
    # ---- 以下为正向证据：看不到就认为未登录 ----
    for t in LOGIN_EVIDENCE_TEXTS:
        if t in body:
            return True
    for m in LOGGED_URL_MARKERS:
        if m in url:
            return True
    return False""",
    '重写 is_logged_in 为正向证据判定')

if not ok:
    print('PATCH_ABORT 有锚点未命中，未写入')
    sys.exit(1)
if s == orig:
    print('PATCH_ABORT 内容无变化')
    sys.exit(1)

io.open(P, 'w', encoding='utf-8').write(s)
print('PATCH_OK 已写入 ' + P)
