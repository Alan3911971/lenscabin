# -*- coding: utf-8 -*-
"""scan_bind.py 补丁（2026-10-10 二维码空白修复）
在服务器上执行：python3 _patch_scan_bind.py
改动：
  1. PLATFORM_PAGES 补 拼多多/唯品会/喜马拉雅 登录页
  2. PLATFORM_CROP 补这三个平台的裁剪区域
  3. userdata_dir_map 补这三个平台的 profile 目录
  4. 「已登录」分支删除上一次的旧二维码，避免前端拿到 20 天前的死码
  5. 修 timeout 分支 browser.close() -> ctx.close()（browser 未定义，会 NameError）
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


# 1) 登录页
rep("    'B站商家': 'https://www.bilibili.com/',\n}",
    "    'B站商家': 'https://www.bilibili.com/',\n"
    "    '拼多多': 'https://www.pinduoduo.com/',\n"
    "    '唯品会': 'https://passport.vip.com/login',\n"
    "    '喜马拉雅': 'https://passport.ximalaya.com/login',\n}",
    'PLATFORM_PAGES +3')

# 2) 裁剪区域
rep("    'B站商家': (0.40, 0.28, 0.60, 0.62),\n}",
    "    'B站商家': (0.40, 0.28, 0.60, 0.62),\n"
    "    '拼多多': (0.40, 0.28, 0.60, 0.62),\n"
    "    '唯品会': (0.40, 0.28, 0.60, 0.62),\n"
    "    '喜马拉雅': (0.40, 0.28, 0.60, 0.62),\n}",
    'PLATFORM_CROP +3')

# 3) profile 目录
rep("        'B站商家': 'bilibili_merchant_userdata',\n    }",
    "        'B站商家': 'bilibili_merchant_userdata',\n"
    "        '拼多多': 'pdd_userdata',\n"
    "        '唯品会': 'vip_userdata',\n"
    "        '喜马拉雅': 'ximalaya_userdata',\n    }",
    'userdata_dir_map +3')

# 4) 已登录分支：删旧二维码（两个 done 分支都要删，轮询分支走到时同样不该留旧图）
rep("""        # 若已登录则直接成功
        if is_logged_in(page):
            try:
                ctx.storage_state(path=os.path.join(PROFILE_ROOT, platform + '.json'))
            except Exception:
                pass
            mark('state_%s' % platform, 'done')""",
    """        # 若已登录则直接成功
        if is_logged_in(page):
            try:
                ctx.storage_state(path=os.path.join(PROFILE_ROOT, platform + '.json'))
            except Exception:
                pass
            # 2026-10-10：已登录不会重新截图，必须清掉上一次的旧二维码，
            # 否则前端拿到的还是几天前的死码（曾显示过 09-19 的残留图）
            _old_qr = os.path.join(QR_DIR, 'scan_%s.png' % platform)
            if os.path.exists(_old_qr):
                os.remove(_old_qr)
            mark('state_%s' % platform, 'done')""",
    '已登录删旧二维码')

rep("""                    mark('state_%s' % platform, 'done')
                    notify_java(platform)
                    print('SCAN_OK')""",
    """                    mark('state_%s' % platform, 'done')
                    _old_qr = os.path.join(QR_DIR, 'scan_%s.png' % platform)
                    if os.path.exists(_old_qr):
                        os.remove(_old_qr)
                    notify_java(platform)
                    print('SCAN_OK')""",
    '扫码成功删旧二维码')

# 5) timeout 分支变量名错误
rep("        browser.close()\n        return 1",
    "        ctx.close()\n        return 1",
    'browser.close -> ctx.close')

if not ok:
    print('PATCH_ABORT 有锚点未命中，未写入')
    sys.exit(1)

if s == orig:
    print('PATCH_ABORT 内容无变化')
    sys.exit(1)

io.open(P, 'w', encoding='utf-8').write(s)
print('PATCH_OK 已写入 ' + P)
