# -*- coding: utf-8 -*-
"""打包小程序全量 + 上传密钥 -> D:\workspace-java\miniapp.tgz（lenscabin-platform/ 前缀）"""
import tarfile, os

ROOT = r'D:\workspace-java\lenscabin-platform'
APP_DIR = os.path.join(ROOT, 'lenscabin-miniapp')
KEY = os.path.join(ROOT, 'private.wx9f54c7127b829f57.key')
OUT = r'D:\workspace-java\miniapp.tgz'
PREFIX = 'lenscabin-platform'

def add(tf, path, relbase):
    for base, dirs, fnames in os.walk(path):
        dirs[:] = [d for d in dirs if d not in ('node_modules', '.git')]
        for fn in fnames:
            fp = os.path.join(base, fn)
            rel = os.path.relpath(fp, relbase)
            tf.add(fp, arcname=PREFIX + '/' + rel.replace('\\', '/'))

with tarfile.open(OUT, 'w:gz') as tf:
    add(tf, APP_DIR, ROOT)
    if os.path.exists(KEY):
        tf.add(KEY, arcname=PREFIX + '/private.wx9f54c7127b829f57.key')

print('PACKED', OUT, os.path.getsize(OUT), 'bytes')
