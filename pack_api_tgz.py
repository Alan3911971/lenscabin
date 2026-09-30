# -*- coding: utf-8 -*-
"""打包 mod-site-api 编译所需源码（根pom + 依赖模块全量 + 其他模块pom占位）"""
import tarfile, os

ROOT = r'D:\workspace-java\lenscabin-platform'
OUT = r'D:\workspace-java\lenscabin-src.tgz'
PREFIX = 'lenscabin-platform'

full_dirs = ['mod-common', 'mod-saas-core', 'mod-site-api']
pom_only = ['mod-admin', 'mod-merchant', 'mod-data-init', 'mod-auth', 'mod-ai-agent', 'mod-site-frontend']
files = ['pom.xml']

def add(tf, path):
    if os.path.isdir(path):
        for base, dirs, fnames in os.walk(path):
            dirs[:] = [d for d in dirs if d not in ('target', '.git', 'node_modules')]
            for fn in fnames:
                fp = os.path.join(base, fn)
                rel = os.path.relpath(fp, ROOT)
                tf.add(fp, arcname=PREFIX + '/' + rel.replace('\\', '/'))
    else:
        rel = os.path.relpath(path, ROOT)
        tf.add(path, arcname=PREFIX + '/' + rel.replace('\\', '/'))

with tarfile.open(OUT, 'w:gz') as tf:
    for f in files:
        add(tf, os.path.join(ROOT, f))
    for d in full_dirs:
        p = os.path.join(ROOT, d)
        if os.path.isdir(p):
            add(tf, p)
    for d in pom_only:
        p = os.path.join(ROOT, d, 'pom.xml')
        if os.path.exists(p):
            add(tf, p)

print('PACKED', OUT, os.path.getsize(OUT), 'bytes')
