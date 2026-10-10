# -*- coding: utf-8 -*-
"""删除 target/ 下残留的 .bak 副本。
Maven resources 插件只做「复制」不做「清理」：源文件移走后，
target/classes 里上一次复制过去的 .bak 仍然在，会被打进 jar。"""
import os

for base in [os.path.join('mod-merchant', 'target')]:
    removed = 0
    for root, dirs, files in os.walk(base):
        for fn in files:
            if '.bak' not in fn:
                continue
            p = os.path.join(root, fn)
            try:
                os.remove(p)
                removed += 1
            except Exception as e:
                print('FAIL', p, str(e)[:60])
    print('%s: 删除 .bak %d 个' % (base, removed))

# 复核
for base in [os.path.join('mod-merchant', 'target')]:
    left = []
    for root, dirs, files in os.walk(base):
        for fn in files:
            if '.bak' in fn:
                left.append(os.path.join(root, fn))
    print('%s: 剩余 %d' % (base, len(left)))
    for p in left[:5]:
        print('   残留:', p)
