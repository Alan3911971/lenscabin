# -*- coding: utf-8 -*-
"""
给「各平台 Agent 自己的 launch(args=...)」补 --no-zygote（2026-10-12）

背景：规矩 58 —— 本机 Chromium 对部分站点会渲染进程 SIGTRAP 崩溃（Page crashed）。
上一轮只在 agents/browser_utils.py 加了 --no-zygote，但 bilibili / video 两个 Agent
各自实现了 _launch() 并自带 args 列表，没走 browser_utils，所以照样崩。
本补丁把所有「自带 args 的 launch」统一补上，幂等（重复执行不重复添加）。
"""
import os
import re
import io

BASE = '/opt/lenscabin-ai-publisher/agents'
MARK = '--no-zygote'

# (文件, 该行必须包含的锚点)
TARGETS = [
    ('bilibili_account.py', "'--disable-dev-shm-usage'"),
    ('video_account.py', "'--no-sandbox'"),
]

# 单行 args=[...] 形式：在右括号 ] 前插入 '--no-zygote'
PAT = re.compile(r"(args=\[[^\]]*?)(\])")


def patch_one(fn, anchor):
    p = os.path.join(BASE, fn)
    src = io.open(p, encoding='utf-8').read()
    if MARK in src.split('\n')[0]:
        pass
    lines = src.split('\n')
    changed = 0
    for i, ln in enumerate(lines):
        if 'args=' not in ln or MARK in ln:
            continue
        if anchor not in ln:
            continue
        m = PAT.search(ln)
        if not m:
            continue
        # 已经是 [...] 形式，插入前保留逗号
        inner = m.group(1).rstrip()
        if not inner.endswith(','):
            inner += ','
        # 注意：注释必须放在 ] 之后，否则会把闭括号一起注释掉导致语法错误
        lines[i] = '%s %s%s  # 2026-10-12 防 Chromium 渲染进程 SIGTRAP（规矩 58）' % (
            inner, ("'%s'," % MARK), m.group(2))
        changed += 1
    if changed == 0:
        return 0
    bak = p + '.bak-nz2-20261012'
    if not os.path.exists(bak):
        io.open(bak, 'w', encoding='utf-8').write(src)
    io.open(p, 'w', encoding='utf-8').write('\n'.join(lines))
    return changed


def main():
    total = 0
    for fn, anchor in TARGETS:
        n = patch_one(fn, anchor)
        print('%-24s 补 %d 处' % (fn, n))
        total += n
    # 校验
    for fn, _ in TARGETS:
        s = io.open(os.path.join(BASE, fn), encoding='utf-8').read()
        print('  %s 含 --no-zygote: %s' % (fn, MARK in s))
    print('合计 %d' % total)


if __name__ == '__main__':
    main()
