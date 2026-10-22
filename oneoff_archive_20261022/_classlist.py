# -*- coding: utf-8 -*-
"""导出 fat jar 里的 .class 清单，用于部署前比对（防止静默丢失只在生产存在的类）。
用法：python _classlist.py <jar路径> <输出txt>
两边（本地新 jar / 生产旧 jar）必须用同一个脚本，排序口径才一致。"""
import os
import sys
import zipfile

z = zipfile.ZipFile(sys.argv[1])
names = sorted(n for n in z.namelist() if n.endswith('.class'))
with open(sys.argv[2], 'w', encoding='utf-8') as f:
    f.write('\n'.join(names))
print('classes=%d size=%d' % (len(names), os.path.getsize(sys.argv[1])))
