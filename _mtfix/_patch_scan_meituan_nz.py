# -*- coding: utf-8 -*-
"""LC-MEITUAN-BIND-1011：给 scan_bind.py 的美团分支追加 --no-zygote

背景：美团创作者登录页 https://czz.meituan.com/new/login 会让本机 Chromium
渲染进程 SIGTRAP 崩溃（前端现象 Aw,Snap! / noVNC 白屏 / dmesg Compositor trap int3）。
13 组启动参数矩阵实测：仅 --no-zygote 能正常渲染，其余 11 个变体全部崩溃。
本补丁只对 platform=='美团' 追加该参数，其他平台参数不变。

幂等：已打过则直接退出，不重复改。
"""
import io, os, sys, time, hashlib, shutil, py_compile

P = '/opt/lenscabin-ai-publisher/scan_bind.py'

OLD = (
    "        ctx = p.chromium.launch_persistent_context(\n"
    "            user_data_dir=userdata_dir,\n"
    "            headless=False,\n"
    "            executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',\n"
    "            args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu',\n"
    "                  '--disable-features=ExternalProtocolDialog'],\n"
)

NEW = (
    "        # 2026-10-11 LC-MEITUAN-BIND-1011：美团创作者登录页(czz.meituan.com)会让\n"
    "        #   本机 Chromium 渲染进程 SIGTRAP 崩溃（前端 Aw,Snap! / noVNC 白屏 /\n"
    "        #   dmesg Compositor trap int3）。13 组启动参数矩阵实测：仅 --no-zygote\n"
    "        #   能正常渲染，其余变体全崩。只对美团追加，其他平台参数完全不变。\n"
    "        _launch_args = ['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu',\n"
    "                        '--disable-features=ExternalProtocolDialog']\n"
    "        if platform == '\u7f8e\u56e2':\n"
    "            _launch_args.append('--no-zygote')\n"
    "        ctx = p.chromium.launch_persistent_context(\n"
    "            user_data_dir=userdata_dir,\n"
    "            headless=False,\n"
    "            executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',\n"
    "            args=_launch_args,\n"
)

src = io.open(P, encoding='utf-8').read()

if '_launch_args' in src and 'args=_launch_args' in src:
    print('ALREADY_PATCHED 已打过，无需重复')
    sys.exit(0)

if src.count(OLD) != 1:
    print('ANCHOR_FAIL 锚点命中 %d 次（应为 1），中止' % src.count(OLD))
    sys.exit(2)

bak = P + '.bak-nz-%s' % time.strftime('%Y%m%d-%H%M%S')
shutil.copy2(P, bak)
print('备份 -> %s' % bak)

dst = src.replace(OLD, NEW, 1)
io.open(P, 'w', encoding='utf-8', newline='').write(dst)

# 语法校验（真失败会写 stderr，坏解释器不写 -> 用 py_compile 显式 make 到临时目录）
try:
    py_compile.compile(P, cfile='/tmp/_scan_nz.pyc', doraise=True)
    print('PY_COMPILE_OK')
except Exception as e:
    print('PY_COMPILE_FAIL %s' % e)
    shutil.copy2(bak, P)
    print('已回滚')
    sys.exit(3)

after = io.open(P, encoding='utf-8').read()
print('len %d -> %d' % (len(src), len(after)))
print('--no-zygote 出现 %d 次' % after.count('--no-zygote'))
for ln in after.splitlines():
    if '_launch_args' in ln or 'no-zygote' in ln:
        print('   | ' + ln)
print('md5 %s' % hashlib.md5(after.encode('utf-8')).hexdigest())
print('PATCH_OK')
