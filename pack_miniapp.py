# -*- coding: utf-8 -*-
"""打包小程序全量 + 上传密钥 -> D:\workspace-java\miniapp.tgz（lenscabin-platform/ 前缀）"""
import tarfile, os

ROOT = r'D:\workspace-java\lenscabin-platform'
APP_DIR = os.path.join(ROOT, 'lenscabin-miniapp')
KEY = os.path.join(ROOT, 'private.wx9f54c7127b829f57.key')
OUT = r'D:\workspace-java\miniapp.tgz'
PREFIX = 'lenscabin-platform'

# 2026-11-18：改为白名单式打包（与 server_upload_run.py 保持同一份清单）。
# 黑名单在这个项目已失效过：两个打包器只排 node_modules/.git/*.log，
# 结果 98 个垃圾文件进包（26 .bak / 9 .sql / 46 .txt / 15 顶层 .py），其中 .sql 是生产库排查脚本。
PACK_TOP_FILES = [
    'app.js', 'app.json', 'app.wxss',
    'project.config.json', 'project.private.config.json', 'sitemap.json',
]
PACK_DIRS = ['pages', 'images', 'utils', 'custom-tab-bar']


def add(tf, path, relbase):
    """只收白名单内的文件：顶层 6 个 + 4 个目录，其余一律不进包"""
    for f in PACK_TOP_FILES:
        fp = os.path.join(path, f)
        if os.path.isfile(fp):
            rel = os.path.relpath(fp, relbase)
            tf.add(fp, arcname=PREFIX + '/' + rel.replace('\\', '/'))
    for d in PACK_DIRS:
        dp = os.path.join(path, d)
        if not os.path.isdir(dp):
            continue
        for base, dirs, fnames in os.walk(dp):
            dirs[:] = [x for x in dirs if x not in ('node_modules', '.git')]
            for fn in fnames:
                # 备份/日志/脚本残留一律不进包（pages/ 内部也有 .bak，实测 17 个）
                low = fn.lower()
                if low.endswith(('.bak', '.sql', '.log', '.out', '.txt')) or '.bak-' in low:
                    continue
                fp = os.path.join(base, fn)
                rel = os.path.relpath(fp, relbase)
                tf.add(fp, arcname=PREFIX + '/' + rel.replace('\\', '/'))

with tarfile.open(OUT, 'w:gz') as tf:
    add(tf, APP_DIR, ROOT)
    if os.path.exists(KEY):
        tf.add(KEY, arcname=PREFIX + '/private.wx9f54c7127b829f57.key')

print('PACKED', OUT, os.path.getsize(OUT), 'bytes')
