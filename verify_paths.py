# -*- coding: utf-8 -*-
import os

base = r'D:\workspace-java\lenscabin-platform'
kg = os.path.join(base, 'docs', '知识图谱.md')
print('知识图谱绝对路径:', kg)
print('文件存在:', os.path.exists(kg))
if os.path.exists(kg):
    k = open(kg, encoding='utf-8').read()
    print('字节数:', len(k))
    print('含2026-09-18段:', '2026-09-18 当前完成状态' in k)
    print('含工具与交接:', '工具与交接' in k)

# 规矩文档确认
rules = os.path.join(base, '规矩文档.txt')
r = open(rules, encoding='utf-8').read()
print('规矩文档含交接手册章节:', 'AI 交接手册（换电脑必读' in r)
print('规矩文档字节数:', len(r))

# shared-memory 确认
import json
d = json.load(open(os.path.join(base, 'shared-memory.json'), encoding='utf-8'))
print('shared-memory handover_doc:', d['handover_20260918'].get('handover_doc', '')[:80])
