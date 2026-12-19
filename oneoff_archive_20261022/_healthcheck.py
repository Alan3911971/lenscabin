# -*- coding: utf-8 -*-
"""
平台扫码「出码体检」v2（只读探测，不改业务配置、不部署）

v1 的 bug：只判断 qrv_<slot> 文件「是否存在」就判 OK，而该文件内容其实是 ok/no，
导致 no_qr 的平台也被判成 OK。v2 改为读内容，必须 == 'ok' 才算真的出码。

另一坑：/tmp/scan_bind 堆积 213 个历史残留标记（含已删平台），必须在开跑前清干净，
否则会读到上一轮的 qrv。

做法：把 scan_bind.py 复制到隔离目录（BASE_DIR 变 → profiles 落隔离区，不污染真实
登录态），逐平台跑真实主流程，超时后读标记判定。每个平台完整输出落 /tmp/hc_<p>.log。

判定口径（与线上一致，绝不用 DOM 元素存在与否当证据）：
  QR_OK   = qrv_<slot> 内容 == 'ok'（脚本内 cv2 已解出真实 URL）
  NO_QR   = state == no_qr   或 qrv 内容 == 'no'
  LOGGED  = 脚本判定已登录（userdata 里有有效登录态）
  ERROR   = state == error
  TIMEOUT = 超过时限仍未出结果
"""
import os
import re
import shutil
import subprocess
import sys
import glob

SRC = '/opt/lenscabin-ai-publisher/scan_bind.py'
ISO = '/opt/lenscabin-ai-publisher/_hc'
MARK_DIR = '/tmp/scan_bind'
QR_DIR = '/opt/lenscabin/uploads/ai/qr'
LOG_DIR = '/tmp/hc'
LIMIT = int(sys.argv[2]) if len(sys.argv) > 2 else 100

KEEP_PREFIX = ('bound_', 'scanned_')  # 幂等/落库标记，删了会重复落库，保留

TARGETS = sys.argv[1].split(',') if len(sys.argv) > 1 else []


def clean_all():
    """清空过程类标记（保留 bound_/scanned_，避免重复落库）"""
    n = 0
    for f in glob.glob(os.path.join(MARK_DIR, '*')):
        b = os.path.basename(f)
        if b.startswith(KEEP_PREFIX):
            continue
        try:
            os.remove(f)
            n += 1
        except Exception:
            pass
    q = 0
    for f in glob.glob(os.path.join(QR_DIR, 'scan_*.png')):
        try:
            os.remove(f)
            q += 1
        except Exception:
            pass
    return n, q


def read(path):
    try:
        return open(path, encoding='utf-8', errors='replace').read().strip()
    except Exception:
        return None


def main():
    if os.path.isdir(ISO):
        shutil.rmtree(ISO)
    os.makedirs(ISO)
    shutil.copy(SRC, os.path.join(ISO, 'scan_bind.py'))
    os.makedirs(LOG_DIR, exist_ok=True)
    n, q = clean_all()
    print('ISO_DIR=%s  清理标记=%d  清理二维码=%d' % (ISO, n, q), flush=True)

    rows = []
    for p in TARGETS:
        slot = p
        cmd = ['timeout', str(LIMIT), 'python3',
               os.path.join(ISO, 'scan_bind.py'), p, 'default']
        try:
            proc = subprocess.run(cmd, capture_output=True, timeout=LIMIT + 40)
            out = (proc.stdout or b'').decode('utf-8', 'replace') + \
                  (proc.stderr or b'').decode('utf-8', 'replace')
        except Exception as e:
            out = 'RUNNER_EXC: %s' % e
        open(os.path.join(LOG_DIR, 'hc_%s.log' % p), 'w', encoding='utf-8').write(out)

        state = read(os.path.join(MARK_DIR, 'state_' + slot))
        qrv = read(os.path.join(MARK_DIR, 'qrv_' + slot))
        noqr = read(os.path.join(MARK_DIR, 'noqr_' + slot))
        err = read(os.path.join(MARK_DIR, 'err_' + slot))
        logged = read(os.path.join(MARK_DIR, 'logged_' + slot))

        if qrv == 'ok':
            verdict = 'QR_OK'
        elif logged:
            verdict = 'LOGGED'
        elif state == 'error' or err:
            verdict = 'ERROR'
        elif state == 'no_qr' or noqr or qrv == 'no':
            verdict = 'NO_QR'
        elif state:
            verdict = 'STATE_' + state
        else:
            verdict = 'TIMEOUT'

        keys = ['qr ok', 'decoded', 'crop_qr', 'no qr', 'noqr', 'societylogin',
                'Traceback', 'tab', 'Timeout', 'timeout', '已登录', 'error']
        tail = [l for l in out.split('\n') if any(k in l for k in keys)]
        note = ' || '.join(t[-100:] for t in tail[-2:])
        qrfile = os.path.join(QR_DIR, 'scan_%s.png' % slot)
        has_file = os.path.exists(qrfile)

        rows.append((p, verdict, state or '-', qrv or '-', has_file, note))
        print('RESULT|%s|%s|state=%s|qrv=%s|file=%s|%s'
              % (p, verdict, state or '-', qrv or '-', has_file, note), flush=True)

    print('\n==== SUMMARY ====')
    for r in rows:
        print('%-8s %-10s state=%-14s qrv=%-4s file=%s' % (r[0], r[1], r[2], r[3], r[4]))
    print('QR_OK =', [r[0] for r in rows if r[1] == 'QR_OK'])
    print('BAD   =', [(r[0], r[1]) for r in rows if r[1] != 'QR_OK'])


if __name__ == '__main__':
    main()
