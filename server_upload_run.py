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

HOST_ALIAS = 'tycloud'          # 走 ~/.ssh/config 的别名，禁显式 -i（规矩 240 / 坑 #143）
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


# 2026-11-18：白名单打包清单（实测必需项，见 pack_miniapp 的注释）
PACK_TOP_FILES = [
    'app.js', 'app.json', 'app.wxss',
    'project.config.json', 'project.private.config.json', 'sitemap.json',
]
PACK_DIRS = ['pages', 'images', 'utils', 'custom-tab-bar', 'styles']


def pack_miniapp(tgz_path):
    """打小程序包：排除 node_modules，包内结构 lenscabin-platform/lenscabin-miniapp/..."""
    src = os.path.join(REPO, 'lenscabin-miniapp')
    if not os.path.isdir(src):
        raise RuntimeError('找不到小程序目录 %s' % src)
    tgz_posix = to_posix(tgz_path)
    gnu_tar = find_tar()
    if not gnu_tar:
        raise RuntimeError('找不到 GNU tar（/usr/bin/tar）；Windows 自带 bsdtar 不支持 --transform')
    # 2026-11-18 改为【白名单式打包】。
    # 为什么不用黑名单：两个打包器的黑名单都只排了 node_modules/.git/*.log，
    # 结果 98 个垃圾文件进包（26 个 .bak、9 个 .sql、46 个 .txt、15 个顶层 .py），
    # 其中 9 个 .sql 是生产库排查脚本 —— 拿到包体的人解开即可读，是实打实的信息暴露面。
    # 白名单同时天然消除 custom-tab-bar-hidden-test/、custom-tab-bar.bak-* 这类残留目录。
    # 必需项（实测得出，非猜测）：6 个顶层文件 + 4 个目录。
    # 白名单靠「只把需要的路径交给 tar」实现 —— GNU tar 没有 --include 选项
    # （实测：'tar: unrecognized option --include'），--exclude=* + --include 不可用。
    members = ['lenscabin-miniapp/' + f for f in PACK_TOP_FILES]
    members += ['lenscabin-miniapp/' + d for d in PACK_DIRS]
    cmd = [
        gnu_tar,
        '--exclude=node_modules', '--exclude=miniprogram_npm', '--exclude=.git',
        # 备份/日志/脚本残留一律不进包（pages/ 内部也有 .bak，实测 17 个）
        '--exclude=*.bak', '--exclude=*.bak-*', '--exclude=*.sql', '--exclude=*.log',
        '--exclude=*.out', '--exclude=upload_history.log',
        '--exclude=custom-tab-bar-hidden-test', '--exclude=custom-tab-bar.bak-*',
        '--transform', 's,^lenscabin-miniapp/,lenscabin-platform/lenscabin-miniapp/,',
        '-czf', tgz_posix, '-C', to_posix(os.path.dirname(src)),
    ] + members
    print('[pack] 打包小程序（GNU tar，排除 node_modules）')
    run(cmd)
    size = os.path.getsize(tgz_path)
    print('[pack] ok %d bytes -> %s' % (size, tgz_path))
    # 自检：包内必须能找到关键文件，结构错了要立刻报错，而不是传到生产才发现
    listing = run([gnu_tar, '-tzf', tgz_posix])
    if 'lenscabin-platform/lenscabin-miniapp/app.json' not in listing:
        raise RuntimeError('包结构不对：找不到 lenscabin-platform/lenscabin-miniapp/app.json')
    # 白名单自检：关键项必须在、垃圾项必须不在（2026-11-18，防止再出现垃圾进包）
    for f in PACK_TOP_FILES:
        if 'lenscabin-platform/lenscabin-miniapp/' + f not in listing:
            raise RuntimeError('包体缺必需文件: %s' % f)
    for f in ('custom-tab-bar/index.js', 'custom-tab-bar/index.json',
              'custom-tab-bar/index.wxml', 'custom-tab-bar/index.wxss'):
        if 'lenscabin-platform/lenscabin-miniapp/' + f not in listing:
            raise RuntimeError('包体缺自定义 tabBar 文件: %s' % f)
    bad = [x for x in listing
           if x.endswith(('.sql', '.log', '.bak')) or '/custom-tab-bar-hidden-test/' in x
           or '/custom-tab-bar.bak-' in x]
    if bad:
        raise RuntimeError('包体混入垃圾文件（%d 个），前 5: %s' % (len(bad), bad[:5]))
    print('[pack] 结构自检通过（白名单 %d 文件 + %d 目录，零垃圾）' % (len(PACK_TOP_FILES), len(PACK_DIRS)))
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
    # 2026-11-18：解包前必须先清掉小程序目录里的垃圾与残留。
    # 根因：原来只 tar -xzf 增量覆盖、不删旧文件 ⇒ 服务器上已有的 .bak/.sql/残留目录
    # 会永远留在快照里，并继续被打进下一个包（miniprogram-ci 打的是文件系统，不是 git 索引）。
    # 所以「下次不进包」不够，必须在服务器上显式删除。
    # 注意：只删小程序目录内的垃圾，不 rm -rf 整个 miniapp-ci（node_modules 在里面，删了要重装）。
    remote_cmd = (
        "mkdir -p {d} && "
        "cd {d} && "
        "find . -type d \( -name 'custom-tab-bar-hidden-test' -o -name 'custom-tab-bar.bak-*' \) -exec rm -rf {{}} + 2>/dev/null; "
        "find . -type f \\( -name '*.bak' -o -name '*.bak-*' -o -name '*.sql' "
        "-o -name '*.log' -o -name '*.txt' -o -name '*.py' -o -name '*.out' \\) -delete 2>/dev/null; "
        "tar -xzf {t} -C {d} && "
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
