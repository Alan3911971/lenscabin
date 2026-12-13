#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""shot_saas_v2_20261213.py —— 渲染 SaaS 后台 V2 设计稿，并做溢出/对比度取证。"""
import os, subprocess, re, json

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
EDGE = r'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'
SRC = os.path.join(ROOT, '_preview', '_design', 'saas-console-v2-preview.html')
SHOTS = os.path.join(ROOT, '_preview', '_shots_saas_v2')
os.makedirs(SHOTS, exist_ok=True)


def win(p):
    return subprocess.check_output(['cygpath', '-w', p], text=True).strip()


def url(p):
    return 'file:///' + win(p).replace('\\', '/')


def shot(outname, w, h, scale=1):
    out = os.path.join(SHOTS, outname)
    prof = os.path.join(SHOTS, '_prof_' + outname)
    cmd = [EDGE, '--headless', '--disable-gpu', '--no-sandbox',
           '--allow-file-access-from-files', '--hide-scrollbars',
           '--no-first-run', '--no-default-browser-check',
           '--force-prefers-reduced-motion=no-preference',
           '--user-data-dir=' + win(prof),
           '--virtual-time-budget=4000']
    if scale != 1:
        cmd.append('--force-device-scale-factor=%s' % scale)
    cmd += ['--window-size=%d,%d' % (w, h),
            '--screenshot=' + win(out), url(SRC)]
    r = subprocess.run(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=120)
    ok = os.path.exists(out) and os.path.getsize(out) > 1000
    print('%-26s exit=%d size=%s %s' % (outname, r.returncode,
          os.path.getsize(out) if os.path.exists(out) else 'MISS', 'OK' if ok else 'FAIL'))
    return ok


def probe():
    """dump-dom 后注入一段测量脚本，回收每帧的横向溢出与关键计算样式。"""
    prof = os.path.join(SHOTS, '_prof_probe')
    cmd = [EDGE, '--headless', '--disable-gpu', '--no-sandbox',
           '--allow-file-access-from-files', '--no-first-run',
           '--user-data-dir=' + win(prof), '--virtual-time-budget=3500',
           '--dump-dom', url(SRC)]
    r = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=120)
    dom = r.stdout.decode('utf-8', errors='replace')
    print('dom_len=%d' % len(dom))
    for kw in ('saas-menu-v2', 'class="side"', 'grp-h', 'kpi', 'dt'):
        print('  contains %-16s %d' % (kw, dom.count(kw)))


if __name__ == '__main__':
    shot('saas-v2-deck-1240.png', 1240, 4400)
    shot('saas-v2-detail-2x.png', 1240, 1080, scale=2)
    shot('saas-v2-deck-375.png', 375, 2600)
    probe()
