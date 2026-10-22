# -*- coding: utf-8 -*-
"""把 mod-merchant/src/main/resources 下所有 *.bak* 备份文件移出到项目根 _backups/from-templates/。
原因：这些文件会被 Maven 原样打进 jar 的 BOOT-INF/classes/（实测 jar 内含 60+ 个），
既增大包体也污染模板目录。备份应该放在 _backups/，不放 resources 下。
只移动，不删除。"""
import os
import shutil

SRC = os.path.join('mod-merchant', 'src', 'main', 'resources')
DST = os.path.join('_backups', 'from-templates')
os.makedirs(DST, exist_ok=True)

moved = 0
failed = []
for root, dirs, files in os.walk(SRC):
    for fn in files:
        if '.bak' not in fn:
            continue
        src = os.path.join(root, fn)
        rel = os.path.relpath(src, SRC).replace(os.sep, '__')
        dst = os.path.join(DST, rel)
        n = 1
        while os.path.exists(dst):
            dst = os.path.join(DST, '%s.%d' % (rel, n))
            n += 1
        try:
            shutil.move(src, dst)
            moved += 1
        except Exception as e:
            failed.append((src, str(e)[:80]))

left = []
for root, dirs, files in os.walk(SRC):
    for fn in files:
        if '.bak' in fn:
            left.append(os.path.join(root, fn))

print('移出 %d 个，失败 %d 个' % (moved, len(failed)))
for s, e in failed[:5]:
    print('  FAIL', s, e)
print('resources 下剩余 .bak 数 =', len(left))
for p in left[:5]:
    print('  残留:', p)
