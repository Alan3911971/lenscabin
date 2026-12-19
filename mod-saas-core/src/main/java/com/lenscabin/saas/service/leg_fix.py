# -*- coding: utf-8 -*-
import io
p = r'D:\workspace-java\lenscabin-platform\mod-saas-core\src\main\java\com\lenscabin\saas\service\HuoshanTryonService.java'
txt = io.open(p, 'r', encoding='utf-8', newline='').read()
lines = txt.split('\n')
out = []
skip = False
removed = 0
for ln in lines:
    if '镜腿处理（最关键）' in ln:
        skip = True
        removed += 1
        continue
    if skip and '不可出现贴纸感或悬浮感' in ln:
        skip = False
        removed += 1
        continue
    if not skip:
        out.append(ln)
txt2 = '\n'.join(out)
io.open(p, 'w', encoding='utf-8', newline='').write(txt2)
print('removed_lines:', removed, 'skip_still:', skip)
print('check_leg_mentions:', txt2.count('镜腿'))
