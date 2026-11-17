# -*- coding: utf-8 -*-
"""服务器上传小程序：传包 -> 装miniprogram-ci -> 跑上传（IPv4出口）

2026-11-17 22:30 重写，修四个导致「上传无留痕 / 上传跑不通」的结构性缺陷：
  ① SSH 端口写死 5366 —— 2026-10 安全事件后已改 8036，新账号下直接连不上，
     上传脚本跑不通 ⇒ 「已上传」拿不到任何返回；
  ② key_filename 写死旧账号路径 C:\\Users\\Administrator\\... —— 换账号即失效；
     改为走系统 ssh 的 Host 别名（~/.ssh/config），不显式指定私钥（规矩 240 / 坑 #143）；
  ③ 依赖 paramiko —— 新账号的 python 环境未必装；改用系统 ssh/scp，零第三方依赖；
  ④ 上传结果只 print 到终端，不落盘 ⇒ 换账号/换机器后无从查证
     （坑 2026-11-17-11）。现在自动追加到 lenscabin-miniapp/upload_history.log。

用法：
  python server_upload_run.py                    # 打包并上传
  python server_upload_run.py --tgz <路径>       # 指定包（默认自动打包）
  python server_upload_run.py --no-pack         # 直接用现成 tgz
  python server_upload_run.py --dry-run         # 只打包不传（打印将上传的内容）
"""
import argparse
import datetime
import json
import os
import re
import shutil
import subprocess
import sys

HOST_ALIAS = 'lenscabin'          # 走 ~/.ssh/config 的别名，禁显式 -i（规矩 240 / 坑 #143）
REMOTE_DIR = '/opt/lenscabin/miniapp-ci'
REMOTE_TGZ = '/tmp/miniapp.tgz'
REPO = os.path.dirname(os.path.abspath(__file__))
DEFAULT_TGZ = r'D:\workspace-java\miniapp.tgz'
UPLOAD_JS = os.path.join(REPO, 'server_upload.js')
HISTORY = os.path.join(REPO, 'lenscabin-miniapp', 'upload_history.log')


def run(cmd, **kw):
    """跑外部命令，打印命令与输出。"""
    print('$ %s' % ' '.join(cmd))
    p = subprocess.run(cmd, capture_output=True, text=True,
                       encoding='utf-8', errors='ignore', **kw)
    out = (p.stdout or '') + (('\n[stderr]\n' + p.stderr) if p.stderr and p.stderr.strip() else '')
    if out.strip():
        print(out.strip()[-3000:])
    if p.returncode != 0:
        raise RuntimeError('命令失败 rc=%s: %s' % (p.returncode, ' '.join(cmd)))
    return out


def to_posix(path):
    """Windows 路径 -> Git Bash POSIX 路径。tar 在 Git Bash 下把 'D:/...' 当远程主机，
    必须转成 '/d/...'（盘符小写 + 前导斜杠）。"""
    p = os.path.abspath(path).replace('\\', '/')
    m = re.match(r'^([A-Za-z]):/(.*)$', p)
    if m:
        return '/%s/%s' % (m.group(1).lower(), m.group(2))
    return p


def find_tar():
    """找 GNU tar。
    Windows 自带的 bsdtar（system32\\tar.exe）不支持 --transform，
    Git Bash 的 GNU tar 才有。必须显式指定，
    因为 subprocess 解析 PATH 时会优先命中 system32 的 bsdtar。
    注意：Windows 版 Python 里 os.path.exists('/usr/bin/tar') 会去 C:\\usr\\bin 找，
    所以要把 POSIX 路径转成 Windows 真实路径再判断。"""
    import glob
    cands = []
    git_root = os.path.expanduser('~')
    for pat in [r'C:\Program Files\Git\usr\bin\tar.exe',
                r'C:\Program Files (x86)\Git\usr\bin\tar.exe',
                os.path.join(git_root, '.workbuddy', 'binaries', 'PortableGit', 'versions')]:
        cands.append(pat)
    for c in cands:
        if c.endswith('tar.exe'):
            if os.path.exists(c):
                return c
        else:
            hits = sorted(glob.glob(os.path.join(c, '*', 'usr', 'bin', 'tar.exe')))
            if hits:
                return hits[-1]
    return None


def pack_miniapp(tgz_path):
    """打小程序包：排除 node_modules，包内结构 lenscabin-platform/lenscabin-miniapp/..."""
    src = os.path.join(REPO, 'lenscabin-miniapp')
    if not os.path.isdir(src):
        raise RuntimeError('找不到小程序目录 %s' % src)
    tgz_posix = to_posix(tgz_path)
    gnu_tar = find_tar()
    if not gnu_tar:
        raise RuntimeError('找不到 GNU tar（/usr/bin/tar）；Windows 自带 bsdtar 不支持 --transform')
    cmd = [
        gnu_tar, '--exclude=node_modules', '--exclude=miniprogram_npm',
        '--exclude=*.log', '--exclude=.git',
        '--transform', 's,^lenscabin-miniapp/,lenscabin-platform/lenscabin-miniapp/,',
        '-czf', tgz_posix, '-C', to_posix(os.path.dirname(src)), 'lenscabin-miniapp',
    ]
    print('[pack] 打包小程序（GNU tar，排除 node_modules）')
    run(cmd)
    size = os.path.getsize(tgz_path)
    print('[pack] ok %d bytes -> %s' % (size, tgz_path))
    # 自检：包内必须能找到关键文件，结构错了要立刻报错，而不是传到生产才发现
    listing = run([gnu_tar, '-tzf', tgz_posix])
    if 'lenscabin-platform/lenscabin-miniapp/app.json' not in listing:
        raise RuntimeError('包结构不对：找不到 lenscabin-platform/lenscabin-miniapp/app.json')
    print('[pack] 结构自检通过')
    return tgz_path


def append_history(line):
    os.makedirs(os.path.dirname(HISTORY), exist_ok=True)
    with open(HISTORY, 'a', encoding='utf-8') as f:
        f.write(line.rstrip('\n') + '\n')
    print('[history] 已留痕: %s' % line)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--tgz', default=DEFAULT_TGZ)
    ap.add_argument('--dry-run', action='store_true')
    ap.add_argument('--no-pack', action='store_true', help='直接用现成的 tgz，不重新打包')
    args = ap.parse_args()

    if not args.no_pack:
        args.tgz = pack_miniapp(args.tgz)
    elif not os.path.exists(args.tgz):
        raise RuntimeError('找不到包 %s' % args.tgz)

    if args.dry_run:
        print('[dry-run] 包已就绪，未连接生产：%s (%d bytes)' % (args.tgz, os.path.getsize(args.tgz)))
        return

    # ---- 传包 + 脚本 ----
    run(['scp', args.tgz, '%s:%s' % (HOST_ALIAS, REMOTE_TGZ)])
    run(['scp', UPLOAD_JS, '%s:/tmp/server_upload.js' % HOST_ALIAS])

    # ---- 增量覆盖（不 rm -rf 整个 miniapp-ci，否则 node_modules 每次重装）----
    remote_cmd = (
        "mkdir -p {d} && tar -xzf {t} -C {d} && "
        "cp /tmp/server_upload.js {d}/server_upload.js && "
        "cd {d} && "
        "(npm ls miniprogram-ci >/dev/null 2>&1 || npm install miniprogram-ci --no-save --silent 2>&1 | tail -3) && "
        "node server_upload.js 2>&1 | tail -25"
    ).format(d=REMOTE_DIR, t=REMOTE_TGZ)

    out = run(['ssh', HOST_ALIAS, remote_cmd])

    # ---- 留痕：解析版本号 / 包大小 / 回执 ----
    version = None
    m = re.search(r"version:\s*'([^']+)'", open(UPLOAD_JS, encoding='utf-8').read())
    if m:
        version = m.group(1)
    # 包大小以微信回执里的 FULL 大小为准（与历史 upload_history.log 口径一致），
    # miniprogram-ci 打的 "upload zip buffer size" 是压缩前缓冲区，两者不等。
    receipt = None
    zip_size = None
    for line in out.splitlines():
        line = line.strip()
        if line.startswith('{') and 'subPackageInfo' in line:
            receipt = line
            try:
                zip_size = str(json.loads(line)['subPackageInfo'][0]['size'])
            except Exception:
                pass
            break
    now = datetime.datetime.now().strftime('%Y-%m-%d %H:%M')
    if 'UPLOAD_OK' in out:
        append_history('%s UPLOAD_OK version=%s zip=%s (自动留痕; 回执: %s)' % (
            now, version or '?', zip_size or '?', receipt or 'n/a'))
        print('[result] UPLOAD_OK version=%s zip=%s' % (version, zip_size))
        print('[next] UPLOAD_OK 只代表已进入 mp 后台「版本管理」，仍需人工走：提交审核 -> 审核通过 -> 发布')
    else:
        append_history('%s UPLOAD_FAIL version=%s (自动留痕; 详见终端输出)' % (now, version or '?'))
        print('[result] UPLOAD_FAIL')
        sys.exit(1)


if __name__ == '__main__':
    main()
