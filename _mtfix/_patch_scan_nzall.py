# -*- coding: utf-8 -*-
"""
补丁3：--no-zygote 全局化。
梨视频(www.pearvideo.com) 与美团(czz.meituan.com) 一样，会让这台机器的 Chromium
渲染进程 SIGTRAP 崩溃 —— 实测日志首行就是 "Page.goto: Page crashed"，
后面所有截图/CDP 调用连锁 Target crashed，最终 state=no_qr（用户看到"也不行"）。
原来只对美团追加 --no-zygote，现在改为所有平台默认追加。
"""
import io
import os
import py_compile
import shutil
import time

SRC = '/opt/lenscabin-ai-publisher/scan_bind.py'
s = io.open(SRC, encoding='utf-8').read()

OLD = ("        _launch_args = ['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu',\n"
       "                        '--disable-features=ExternalProtocolDialog']\n"
       "        if platform == '\u7f8e\u56e2':\n"
       "            _launch_args.append('--no-zygote')\n")
NEW = ("        _launch_args = ['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu',\n"
       "                        '--disable-features=ExternalProtocolDialog']\n"
       "        # 2026-10-11：美团(czz.meituan.com)、梨视频(www.pearvideo.com) 等站点会让\n"
       "        #   本机 Chromium 渲染进程 SIGTRAP 崩溃（Aw,Snap! / noVNC 白屏 /\n"
       "        #   dmesg Compositor trap int3），实测仅 --no-zygote 能正常渲染。\n"
       "        #   原先只给美团追加，现改为全局默认（对普通页面无副作用）。\n"
       "        _launch_args.append('--no-zygote')\n")

if "if platform == '\u7f8e\u56e2':" not in s and '_launch_args.append' in s:
    print('ALREADY_PATCHED')
    raise SystemExit(0)
if s.count(OLD) != 1:
    print('ANCHOR=%d' % s.count(OLD))
    raise SystemExit(1)

s = s.replace(OLD, NEW)
BAK = SRC + '.bak-nzall-' + time.strftime('%Y%m%d-%H%M%S')
shutil.copy2(SRC, BAK)
io.open(SRC, 'w', encoding='utf-8').write(s)
py_compile.compile(SRC, doraise=True)
print('PATCHED backup=%s size %d -> %d' % (BAK, os.path.getsize(BAK), os.path.getsize(SRC)))
print('py_compile OK')
