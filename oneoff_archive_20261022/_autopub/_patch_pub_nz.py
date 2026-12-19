# -*- coding: utf-8 -*-
"""
给发布 Agent 的浏览器启动参数加 --no-zygote
与 scan_bind.py 同因：本机 Chromium 渲染进程在这些站点上 SIGTRAP 崩溃
（Page.goto: Page crashed / Target crashed / dmesg Compositor trap int3）。
"""
import io
import os
import shutil
import py_compile
from datetime import datetime

P = '/opt/lenscabin-ai-publisher/agents/browser_utils.py'
src = io.open(P, encoding='utf-8').read()

if '--no-zygote' in src:
    print('SKIP: 已含 --no-zygote')
    raise SystemExit(0)

ANCHOR = "            '--disable-renderer-backgrounding',\n"
if ANCHOR not in src:
    print('FAIL: 未找到锚点')
    raise SystemExit(1)

BAK = P + '.bak-nz-' + datetime.now().strftime('%Y%m%d-%H%M%S')
shutil.copy2(P, BAK)

new = src.replace(
    ANCHOR,
    ANCHOR + "            '--no-zygote',  # 2026-10-11 本机 Chromium 渲染进程崩溃（同 scan_bind.py）\n",
    1)

io.open(P, 'w', encoding='utf-8').write(new)
py_compile.compile(P, doraise=True)
print('OK 备份=%s' % BAK)
print('    %d -> %d 字节' % (len(src), len(new)))
print('   --no-zygote in file =', '--no-zygote' in io.open(P, encoding='utf-8').read())
